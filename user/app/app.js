// This app view uses the same accounts and API as the existing website.
const pages = {
  home: document.querySelector('#home-page'),
  bookings: document.querySelector('#bookings-page'),
  account: document.querySelector('#account-page')
};
const notice = document.querySelector('#notice');
const badge = document.querySelector('#badge');
const dialog = document.querySelector('#booking-dialog');
const form = document.querySelector('#booking-form');
let role = new URLSearchParams(location.search).get('role') === 'owner' ? 'owner' : 'customer';
// "#bookings" opens the bookings page first, for the link after a booking on the website.
let currentPage = location.hash === '#bookings' ? 'bookings' : 'home';
let renderNumber = 0;
let selectedItem = null;
let bookingInProgress = false;
// Translate fixed interface text, never names supplied by customers or shops.
function tr(text) { return window.foodSaveTranslate ? window.foodSaveTranslate(text) : text; }
function format(text, values) { return tr(text).replace(/\{(\w+)\}/g, (match, key) => String(values[key] ?? match)); }

function element(tag, text, className) {
  const node = document.createElement(tag);
  if (text !== undefined) node.textContent = text;
  if (className) node.className = className;
  return node;
}
function heading(page, eyebrow, title, description) {
  page.replaceChildren(element('p', tr(eyebrow), 'eyebrow'));
  const titleNode = element('h1', tr(title));
  titleNode.id = page.id.replace('-page', '-title');
  page.append(titleNode, element('p', tr(description), 'muted'));
}
function button(text, action, secondary = false) {
  const node = element('button', tr(text), secondary ? 'button secondary' : 'button');
  node.type = 'button';
  node.addEventListener('click', action);
  return node;
}
function link(text, href, secondary = false) {
  const node = element('a', tr(text), secondary ? 'button secondary' : 'button');
  node.href = href;
  return node;
}
function money(value) { return '¥' + Number(value || 0).toLocaleString('ja-JP'); }
function date(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : 'Not available'; }
async function api(path, options = {}) {
  const response = await fetch(path, { cache: 'no-store', ...options });
  if (!response.ok) {
    const error = new Error('Could not load this information. Please try again.'); error.status = response.status;
    // The server sends a short reason for expected errors, for example a sold-out item.
    try { error.serverMessage = (await response.json()).message || ''; } catch (ignored) { error.serverMessage = ''; }
    throw error;
  }
  return response.json();
}
function jsonPost(body) { return { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }; }
function showMessage(text) { notice.textContent = tr(text); }
function empty(container, text) { container.append(element('p', tr(text), 'empty')); }
function switchRole(next) {
  role = next;
  currentPage = 'home';
  history.replaceState(null, '', role === 'owner' ? '?role=owner' : location.pathname);
  showMessage('');
  render();
}
document.querySelector('#customer-role').addEventListener('click', () => switchRole('customer'));
document.querySelector('#owner-role').addEventListener('click', () => switchRole('owner'));
document.querySelectorAll('[data-page]').forEach(node => node.addEventListener('click', () => {
  currentPage = node.dataset.page;
  showMessage('');
  render();
}));

async function updateBadge(expectedRole = role) {
  try {
    await api(expectedRole === 'owner' ? '/api/owner/me' : '/api/customer/me');
    const url = expectedRole === 'owner' ? '/api/owner/bookings/notifications' : '/api/my-bookings/notifications';
    const notes = await api(url);
    if (role !== expectedRole) return;
    badge.textContent = String(notes.length);
    badge.hidden = notes.length === 0;
    const label = document.querySelector('#bookings-label').textContent;
    document.querySelector('[data-page="bookings"]').setAttribute('aria-label', notes.length ? `${label}, ${format('{count} unread notifications', { count: notes.length })}` : label);
  } catch (error) { if (role === expectedRole) { badge.hidden = true; document.querySelector('[data-page="bookings"]').removeAttribute('aria-label'); } }
}
// Mark as read only the updates for bookings that are on the screen. A newer booking keeps its badge.
async function markRead(expectedRole, shownBookings) {
  const path = expectedRole === 'owner' ? '/api/owner/bookings/notifications' : '/api/my-bookings/notifications';
  const shown = new Set(shownBookings.map(booking => String(booking.id)));
  const ids = (await api(path)).filter(note => shown.has(String(note.bookingId))).map(note => note.id);
  if (ids.length) await api(path + '/read', jsonPost({ ids }));
  await updateBadge(expectedRole);
}
// Only signed-in people may see the app. Anyone else goes to the matching sign-in page.
function goToSignIn(expectedRole) {
  location.replace(expectedRole === 'owner' ? '../../Shop%20owner%20log%20in%20screen/shop-owner-login.html?from=app' : '../login.html?from=app');
}

async function customerHome(page) {
  heading(page, 'Good food, good neighbors', 'Find something good.', 'Discover food from local shops and reserve it for pickup.');
  const hero = element('div', undefined, 'hero');
  hero.append(element('p', tr('A LITTLE GOOD GOES A LONG WAY'), 'eyebrow'), element('h2', tr('Save food near you.')), element('p', tr('Fresh finds, at a friendlier price.'), 'muted'));
  page.append(hero, element('h2', tr("Today's food")));
  const items = await api('/api/items');
  if (!items.length) { empty(page, 'There are no food items available right now. Please check back later.'); return; }
  const grid = element('div', undefined, 'grid');
  for (const item of items) {
    const card = element('article', undefined, 'card');
    const image = document.createElement('img');
    image.className = 'food-image'; image.src = item.photo; image.alt = item.name; image.loading = 'lazy';
    const price = element('p', undefined, 'price'); price.append(document.createTextNode(money(item.salePrice)), element('del', money(item.originalPrice)));
    const reserve = button('Reserve', () => openBooking(item));
    if (item.soldOut || Number(item.quantity) <= 0) { reserve.disabled = true; reserve.textContent = tr('Sold out'); }
    const imageButton = element('button', undefined, 'food-photo-button'); imageButton.type = 'button';
    imageButton.setAttribute('aria-label', tr('View details') + ': ' + item.name); imageButton.append(image);
    imageButton.addEventListener('click', () => showProductDetails(item));
    const details = button('View details', () => showProductDetails(item), true);
    card.append(imageButton, details, element('h3', item.name), element('p', `${item.shopName} · ${format('{count} portions · Reserve by {date}', { count: item.quantity, date: date(item.deadline) })}`, 'muted'), price, reserve);
    grid.append(card);
  }
  page.append(grid);
}
// The first image is on the card; this gallery loads every saved image.
const productDialog = document.querySelector('#product-dialog');
const imageDialog = document.querySelector('#image-dialog');
let galleryPhotos = [];
let currentPhoto = 0;
async function showProductDetails(item) {
  document.querySelector('#product-title').textContent = item.name;
  document.querySelector('#product-shop').textContent = item.shopName;
  document.querySelector('#product-prices').textContent = format('Original {price}', { price: money(item.originalPrice) }) + ' · ' + money(item.salePrice);
  document.querySelector('#product-deadline').textContent = format('Reserve by {deadline}', { deadline: date(item.deadline) });
  const container = document.querySelector('#product-photos'); container.replaceChildren();
  productDialog.showModal();
  try {
    galleryPhotos = await api('/api/items/' + item.id + '/photos');
    galleryPhotos.forEach((url, index) => {
      const thumbnail = document.createElement('button'); thumbnail.type = 'button'; thumbnail.className = 'photo-thumbnail';
      thumbnail.setAttribute('aria-label', tr('Enlarge photo') + ' ' + (index + 1));
      const image = document.createElement('img'); image.src = url; image.alt = item.name; thumbnail.append(image);
      thumbnail.addEventListener('click', () => { currentPhoto = index; showLargePhoto(); imageDialog.showModal(); });
      container.append(thumbnail);
    });
  } catch (error) { container.textContent = tr('Could not load photos. Please try again.'); }
}
function showLargePhoto() {
  const image = document.querySelector('#large-photo'); image.src = galleryPhotos[currentPhoto]; image.alt = document.querySelector('#product-title').textContent;
  document.querySelector('#photo-number').textContent = (currentPhoto + 1) + ' / ' + galleryPhotos.length;
  document.querySelector('#previous-photo').disabled = currentPhoto === 0;
  document.querySelector('#next-photo').disabled = currentPhoto === galleryPhotos.length - 1;
}
document.querySelector('#close-product').addEventListener('click', () => productDialog.close());
document.querySelector('#close-image').addEventListener('click', () => imageDialog.close());
document.querySelector('#previous-photo').addEventListener('click', () => { if (currentPhoto > 0) { currentPhoto--; showLargePhoto(); } });
document.querySelector('#next-photo').addEventListener('click', () => { if (currentPhoto + 1 < galleryPhotos.length) { currentPhoto++; showLargePhoto(); } });

async function ownerHome(page) {
  heading(page, 'Your shop, at a glance', 'Welcome back.', 'Manage your food and keep up with customer bookings.');
  let owner;
  try { owner = await api('/api/owner/me'); } catch (error) { if (error.status === 401) { goToSignIn('owner'); return; } throw error; }
  const [items, bookings] = await Promise.all([api('/api/owner/items'), api('/api/owner/bookings')]);
  const hero = element('div', undefined, 'hero');
  hero.append(element('p', owner.shopName, 'eyebrow'), element('h2', tr('Your shop today')), element('p', format('{items} food items · {bookings} awaiting pickup', { items: items.length, bookings: bookings.filter(b => b.status === 'REQUESTED').length }), 'muted'));
  const actions = element('div', undefined, 'button-row');
  actions.append(link('Add or manage food', '../../Shop%20owner%20log%20in%20screen/food-reservation.html'), button('View bookings', () => { currentPage = 'bookings'; render(); }, true));
  page.append(hero, actions, element('h2', tr('Your food')));
  if (!items.length) { empty(page, 'Your shop has not added any food yet.'); return; }
  const grid = element('div', undefined, 'grid');
  for (const item of items) {
    const card = element('article', undefined, 'card');
    card.append(element('h3', item.name), element('p', `${format('{count} portions', { count: item.quantity })} · ${money(item.salePrice)}`, 'muted'), element('p', tr(item.expired ? 'Expired' : item.soldOut || Number(item.quantity) <= 0 ? 'Sold out' : 'Available'), 'status'));
    grid.append(card);
  }
  page.append(grid);
}
async function bookingsPage(page, expectedRole) {
  const owner = expectedRole === 'owner';
  heading(page, owner ? 'Your shop' : 'Your reservations', owner ? 'Bookings' : 'My bookings', owner ? 'Keep track of your customers’ pickups.' : 'See your upcoming pickups and previous orders.');
  let bookings;
  try { bookings = await api(owner ? '/api/owner/bookings' : '/api/my-bookings'); }
  catch (error) { if (error.status === 401) { goToSignIn(expectedRole); return; } throw error; }
  if (!bookings.length) empty(page, 'There are no bookings to show yet.');
  else {
    const grid = element('div', undefined, 'grid');
    for (const booking of bookings) {
      const card = element('article', undefined, 'card');
      const open = booking.status === 'REQUESTED';
      card.append(element('h3', owner ? booking.productName : booking.foodName), element('p', owner ? `${tr('Customer')}: ${booking.customerName}` : `${tr('Shop name')}: ${booking.shopName}`, 'muted'), element('p', `#${booking.id} · ${tr('Quantity')}: ${booking.quantity}`, 'muted'), element('p', `${tr('Total')}: ${money(booking.totalPrice)} · ${date(owner ? booking.reservedAt : booking.bookedAt)}`, 'muted'));
      if (!owner && open && booking.deadline) card.append(element('p', format('Pick up by {date}', { date: date(booking.deadline) }), 'muted'));
      card.append(element('p', tr(statusLabel(booking.status)), `status ${open ? 'status-waiting' : 'status-picked'}`));
      if (open) {
        const actions = element('div', undefined, 'button-row');
        if (owner) {
          const pickup = button('Mark as picked up', () => changeBooking(pickup, 'Mark this booking as picked up?', `/api/owner/bookings/${encodeURIComponent(booking.id)}/pickup`, 'Booking marked as picked up.'));
          const cancel = button('Cancel booking', () => changeBooking(cancel, 'Cancel this booking? Use this for a no-show or when the food is not available. The customer is told, and the portions go back to your stock.', `/api/owner/bookings/${encodeURIComponent(booking.id)}/cancel`, 'Booking cancelled.'), true);
          actions.append(pickup, cancel);
        } else {
          const cancel = button('Cancel booking', () => changeBooking(cancel, 'Cancel this booking? The portions go back to the shop.', `/api/my-bookings/${encodeURIComponent(booking.id)}/cancel`, 'Booking cancelled.'), true);
          actions.append(cancel);
        }
        card.append(actions);
      }
      grid.append(card);
    }
    page.append(grid);
  }
  try { await markRead(expectedRole, bookings); } catch (error) { showMessage('Bookings loaded, but notifications could not be marked as read.'); }
}
function statusLabel(status) {
  return { REQUESTED: 'Awaiting pickup', PICKED_UP: 'Picked up', CANCELLED: 'Cancelled', CANCELLED_BY_SHOP: 'Cancelled by the shop' }[status] || 'Awaiting pickup';
}
// Pickup and cancel cannot be undone, so each one asks first.
async function changeBooking(control, question, path, done) {
  if (!confirm(tr(question))) return;
  control.disabled = true;
  try { await api(path, { method: 'POST' }); showMessage(done); await render(); }
  catch (error) {
    if (error.status === 401) { goToSignIn(role); return; }
    showMessage(error.status === 409 ? 'This booking has already changed. The list is now up to date.' : 'Could not update the booking. Please try again.');
    if (error.status === 409) await render(); else control.disabled = false;
  }
}
async function accountPage(page, expectedRole) {
  const owner = expectedRole === 'owner';
  heading(page, owner ? 'Your shop' : 'Your details', 'My account', owner ? 'Your shop details in one place.' : 'Your account details in one place.');
  let user;
  try { user = await api(owner ? '/api/owner/me' : '/api/customer/me'); }
  catch (error) { if (error.status === 401) { goToSignIn(expectedRole); return; } throw error; }
  const card = element('div', undefined, 'card');
  card.append(element('h2', tr(owner ? 'Shop profile' : 'Profile')));
  card.append(element('p', owner ? `${tr('Shop name')}: ${user.shopName}` : `${tr('Name')}: ${user.name}`, 'muted'));
  if (!owner) card.append(element('p', `${tr('Email address')}: ${user.email}`, 'muted'));
  card.append(element('p', `${tr('Account type')}: ${tr(owner ? 'Shop owner' : 'Customer')}`, 'muted'));
  const signOut = button('Sign out', async () => {
    signOut.disabled = true;
    try { await api(owner ? '/api/logout' : '/api/customer/logout', { method: 'POST' }); location.replace(owner ? '../../Shop%20owner%20log%20in%20screen/shop-owner-login.html' : '../index.html?v=customer-login'); }
    catch (error) { showMessage('Could not sign out. Please try again.'); signOut.disabled = false; }
  }, true);
  card.append(signOut); page.append(card);
}
async function render() {
  const run = ++renderNumber;
  const expectedRole = role;
  const targetPage = currentPage;
  document.querySelector('#customer-role').setAttribute('aria-pressed', String(role === 'customer'));
  document.querySelector('#owner-role').setAttribute('aria-pressed', String(role === 'owner'));
  document.querySelector('#bookings-label').textContent = tr(role === 'owner' ? 'Bookings' : 'My bookings');
  document.querySelector('#app-home').href = role === 'owner' ? 'index.html?role=owner' : 'index.html';
  Object.entries(pages).forEach(([name, page]) => { page.hidden = name !== targetPage; });
  document.querySelectorAll('[data-page]').forEach(node => { if (node.dataset.page === targetPage) node.setAttribute('aria-current', 'page'); else node.removeAttribute('aria-current'); });
  const scratch = document.createElement('section'); scratch.id = pages[targetPage].id;
  pages[targetPage].replaceChildren(element('p', 'Loading…', 'muted'));
  try {
    // Check the correct account type before displaying any app page.
    try { await api(expectedRole === 'owner' ? '/api/owner/me' : '/api/customer/me'); }
    catch (error) {
      if (error.status !== 401) throw error;
      if (run === renderNumber) goToSignIn(expectedRole);
      return;
    }
    if (run !== renderNumber) return;
    if (targetPage === 'home') await (expectedRole === 'owner' ? ownerHome(scratch) : customerHome(scratch));
    else if (targetPage === 'bookings') await bookingsPage(scratch, expectedRole);
    else await accountPage(scratch, expectedRole);
    if (run === renderNumber) pages[targetPage].replaceChildren(...scratch.childNodes);
  } catch (error) { if (run === renderNumber) pages[targetPage].replaceChildren(element('p', 'Could not load this page. Please check your connection and try again.', 'empty')); }
  if (run === renderNumber) updateBadge(expectedRole);
}

async function openBooking(item) {
  selectedItem = item;
  form.reset();
  document.querySelector('#booking-error').textContent = '';
  document.querySelector('#booking-product').textContent = format('{item} · {price} each', { item: item.name, price: money(item.salePrice) });
  // One booking can hold up to 20 portions; the server checks the same limit.
  const quantity = document.querySelector('#quantity'); quantity.value = 1; quantity.max = Math.min(Number(item.quantity), 20);
  updateTotal();
  try { await api('/api/customer/me'); }
  catch (error) { if (error.status === 401) { goToSignIn('customer'); return; } showMessage('Could not check your account. Please try again.'); return; }
  dialog.showModal();
}
function updateTotal() { document.querySelector('#booking-total').textContent = selectedItem ? `${tr('Total')}: ${money(Number(document.querySelector('#quantity').value) * Number(selectedItem.salePrice))}` : ''; }
document.querySelector('#quantity').addEventListener('input', updateTotal);
document.querySelector('#close-dialog').addEventListener('click', () => { if (!bookingInProgress) dialog.close(); });
dialog.addEventListener('cancel', event => { if (bookingInProgress) event.preventDefault(); });
form.addEventListener('submit', async event => {
  event.preventDefault();
  if (bookingInProgress) return;
  bookingInProgress = true;
  const submit = form.querySelector('[type=submit]'); submit.disabled = true;
  const close = document.querySelector('#close-dialog'); close.disabled = true;
  submit.textContent = 'Reserving your food…';
  document.querySelector('#booking-error').textContent = '';
  try {
    await api('/api/customer/me');
    const result = await api('/api/bookings', jsonPost({ itemId: selectedItem.id, quantity: Number(form.elements.quantity.value) }));
    dialog.close(); showMessage(format('Booking #{id} requested. Total: {total}. Reserve by {deadline}.', { id: result.id, total: money(result.totalPrice), deadline: date(selectedItem.deadline) })); currentPage = 'bookings'; await render();
  } catch (error) { document.querySelector('#booking-error').textContent = error.status === 401 ? 'Your session has expired. Close this window and sign in again.' : error.status === 409 ? 'This item is no longer available in that quantity. Please refresh and try again.' : error.status === 400 ? tr(error.serverMessage || 'Please choose between 1 and 20 portions.') : 'Could not make the booking. Please check your details and try again.'; }
  finally { bookingInProgress = false; submit.disabled = false; close.disabled = false; submit.textContent = 'Confirm booking →'; }
});
render();
// After signing out in another tab, a page restored from the back button checks the account again.
window.addEventListener('pageshow', event => { if (event.persisted) render(); });
window.addEventListener('languagechange', () => render());
setInterval(() => { if (!document.hidden) updateBadge(); }, 30000);
document.addEventListener('visibilitychange', () => { if (!document.hidden) updateBadge(); });

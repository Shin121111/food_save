// Each notification represents a new booking for the signed-in shop.
const ownerBookingBadge = document.querySelector('#owner-booking-count');
const ownerBookingLink = document.querySelector('#owner-booking-link');

function showOwnerUnreadCount(count) {
  if (!ownerBookingBadge || !ownerBookingLink) return;
  ownerBookingBadge.textContent = String(count);
  ownerBookingBadge.hidden = count === 0;
  const name = window.foodSaveTranslate ? window.foodSaveTranslate('Bookings') : 'Bookings';
  const unread = window.foodSaveFormat ? window.foodSaveFormat('{count} unread bookings', { count }) : `${count} unread bookings`;
  ownerBookingLink.setAttribute('aria-label', count ? `${name}, ${unread}` : name);
}
window.addEventListener('languagechange', () => showOwnerUnreadCount(ownerBookingBadge && !ownerBookingBadge.hidden ? Number(ownerBookingBadge.textContent) || 0 : 0));

async function getOwnerUnreadNotifications() {
  const response = await fetch('/api/owner/bookings/notifications', { cache: 'no-store' });
  if (!response.ok) throw new Error('Could not load booking notifications');
  return response.json();
}

async function refreshOwnerBookingBadge() {
  try { showOwnerUnreadCount((await getOwnerUnreadNotifications()).length); }
  catch (error) { /* Keep the last known count until the next successful check. */ }
}

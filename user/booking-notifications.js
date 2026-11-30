// The badge counts unread booking status changes, not bookings.
const bookingBadge = document.querySelector('#booking-count');
const bookingLink = document.querySelector('#booking-link');

function showUnreadCount(count) {
  if (!bookingBadge || !bookingLink) return;
  bookingBadge.textContent = String(count);
  bookingBadge.hidden = count === 0;
  const name = window.foodSaveTranslate ? window.foodSaveTranslate('My bookings') : 'My bookings';
  const unread = window.foodSaveFormat ? window.foodSaveFormat('{count} unread status updates', { count }) : `${count} unread status updates`;
  bookingLink.setAttribute('aria-label', count ? `${name}, ${unread}` : name);
}
window.addEventListener('languagechange', () => showUnreadCount(bookingBadge && !bookingBadge.hidden ? Number(bookingBadge.textContent) || 0 : 0));

async function getUnreadNotifications() {
  const response = await fetch('/api/my-bookings/notifications', { cache: 'no-store' });
  if (!response.ok) throw new Error('Could not load booking updates');
  return response.json();
}

async function refreshBookingBadge() {
  try { showUnreadCount((await getUnreadNotifications()).length); }
  catch (error) { /* Keep the last known count until the next successful check. */ }
}

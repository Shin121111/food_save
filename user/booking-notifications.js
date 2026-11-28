// The badge counts unread booking status changes, not bookings.
const bookingBadge = document.querySelector('#booking-count');
const bookingLink = document.querySelector('#booking-link');

function showUnreadCount(count) {
  if (!bookingBadge || !bookingLink) return;
  bookingBadge.textContent = String(count);
  bookingBadge.hidden = count === 0;
  bookingLink.setAttribute('aria-label', count ? `My bookings, ${count} unread status ${count === 1 ? 'update' : 'updates'}` : 'My bookings');
}

async function getUnreadNotifications() {
  const response = await fetch('/api/my-bookings/notifications', { cache: 'no-store' });
  if (!response.ok) throw new Error('Could not load booking updates');
  return response.json();
}

async function refreshBookingBadge() {
  try { showUnreadCount((await getUnreadNotifications()).length); }
  catch (error) { /* Keep the last known count until the next successful check. */ }
}

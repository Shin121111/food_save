async function loadAccount() {
  try {
    const response = await fetch('/api/customer/me');
    if (response.status === 401) { location.href = 'login.html'; return; }
    if (!response.ok) throw new Error();
    const customer = await response.json();
    document.querySelector('#account-name').textContent = customer.name;
    document.querySelector('#account-email').textContent = customer.email;
  } catch (error) { document.querySelector('#account-name').textContent = window.foodSaveTranslate ? window.foodSaveTranslate('Could not load your account.') : 'Could not load your account.'; }
}
document.querySelector('#customer-sign-out').addEventListener('click', async () => {
  try {
    const response = await fetch('/api/customer/logout', { method: 'POST' });
    if (!response.ok) throw new Error();
    location.href = 'index.html?v=customer-login';
  } catch (error) { document.querySelector('#account-message').textContent = 'Could not sign out. Please try again.'; }
});
loadAccount();
window.addEventListener('pageshow', refreshBookingBadge);
document.addEventListener('visibilitychange', () => { if (!document.hidden) refreshBookingBadge(); });
setInterval(() => { if (!document.hidden) refreshBookingBadge(); }, 30000);

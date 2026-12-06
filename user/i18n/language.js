// Shared website language preference. Only interface text is translated.
(function () {
  const supported = ['en', 'ja', 'my', 'ne'];
  let language = 'en';
  try { language = localStorage.getItem('food-save-language') || 'en'; } catch (error) { /* Storage can be unavailable. */ }
  if (!supported.includes(language)) language = 'en';
  let messages = {};
  let requestNumber = 0;
  const originalTitle = document.title;
  const originals = new WeakMap();
  const excluded = '#items-list, #food-grid, #booking-list, #home-page, #bookings-page, #account-page, #preview-grid';
  const userContent = '#product-title, #product-shop, #account-name, #account-email, #review-product, #booking-loading-item, #booking-product';
  const safeDynamic = 'button, label, .booking-status, .status, .availability, .portion-stock, .sold-out-ribbon, .sale-label, .price-not-set, .empty, .empty-state strong, .empty-state span, .empty-bookings h2, .empty-bookings p, .login-message, .form-message, .field-error, #notice, #source-notice, #account-message, #booking-error, #booking-error-message, #form-eyebrow, #form-title, #form-description, #toggle-prompt, #home-page h1, #home-page h2, #bookings-page h1, #account-page h1';

  function translateText(node) {
    const parent = node.parentElement;
    if (!parent || parent.closest('script, style, svg, option, [data-language-selector]') || parent.closest(userContent)) return;
    if (parent.closest(excluded) && !parent.closest(safeDynamic)) return;
    const raw = node.nodeValue;
    const saved = originals.get(node);
    const english = saved && raw === saved.last ? saved.english : raw;
    const key = english.trim();
    if (!key || !(key in messages) && !saved) return;
    const translated = messages[key] || key;
    const next = english.replace(key, translated);
    originals.set(node, { english, last: next });
    if (raw !== next) node.nodeValue = next;
  }
  function translateAttributes(element) {
    if (element.closest('[data-language-selector]') || element.closest(excluded) || element.closest(userContent)) return;
    for (const name of ['placeholder', 'aria-label', 'title']) {
      const value = element.getAttribute(name);
      if (!value) continue;
      const key = 'data-original-' + name;
      if (!element.hasAttribute(key) && messages[value]) element.setAttribute(key, value);
      const original = element.getAttribute(key);
      if (original) element.setAttribute(name, messages[original] || original);
    }
  }
  function apply(root) {
    if (root.nodeType === Node.TEXT_NODE) { translateText(root); return; }
    if (root.nodeType !== Node.ELEMENT_NODE && root.nodeType !== Node.DOCUMENT_NODE) return;
    if (root.nodeType === Node.ELEMENT_NODE) translateAttributes(root);
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT);
    while (walker.nextNode()) {
      if (walker.currentNode.nodeType === Node.TEXT_NODE) translateText(walker.currentNode);
      else translateAttributes(walker.currentNode);
    }
  }
  async function setLanguage(next) {
    language = supported.includes(next) ? next : 'en';
    const request = ++requestNumber;
    try { localStorage.setItem('food-save-language', language); } catch (error) { /* Language works for this page. */ }
    let nextMessages = {};
    try {
      const response = await fetch('/user/i18n/' + language + '.json', { cache: 'no-store' });
      if (!response.ok) throw new Error('Translation unavailable');
      nextMessages = await response.json();
    } catch (error) { /* Fall back to the English text. */ }
    if (request !== requestNumber) return;
    messages = nextMessages;
    document.documentElement.lang = language === 'my' ? 'my' : language;
    document.title = messages[originalTitle] || originalTitle;
    document.querySelector('#language-label').textContent = messages.Language || 'Language';
    apply(document.body);
    window.dispatchEvent(new CustomEvent('languagechange', { detail: language }));
  }
  window.foodSaveTranslate = text => messages[text] || text;
  window.foodSaveFormat = (text, values) => window.foodSaveTranslate(text).replace(/\{(\w+)\}/g, (match, key) => String(values[key] ?? match));
  // Translate browser form-validation messages without replacing custom checks.
  document.addEventListener('invalid', function (event) {
    const field = event.target;
    if (typeof field.setCustomValidity !== 'function') return;
    if (field.dataset.languageValidation) { field.setCustomValidity(''); delete field.dataset.languageValidation; }
    const valid = field.validity;
    if (!valid || valid.valid || valid.customError) return;
    let message;
    if (valid.valueMissing) message = window.foodSaveTranslate('Please fill out this field.');
    else if (valid.typeMismatch && field.type === 'email') message = window.foodSaveTranslate('Please enter a valid email address.');
    else if (valid.tooShort) message = window.foodSaveFormat('Please use at least {count} characters.', { count: field.minLength });
    else if (valid.tooLong) message = window.foodSaveFormat('Please use no more than {count} characters.', { count: field.maxLength });
    else if (valid.rangeUnderflow) message = window.foodSaveFormat('Please choose a value of at least {value}.', { value: field.min });
    else if (valid.rangeOverflow) message = window.foodSaveFormat('Please choose a value no greater than {value}.', { value: field.max });
    else message = window.foodSaveTranslate('Please enter a valid value.');
    field.dataset.languageValidation = 'true';
    field.setCustomValidity(message);
  }, true);
  function clearValidation(event) {
    const field = event.target;
    if (field.dataset && field.dataset.languageValidation && typeof field.setCustomValidity === 'function') {
      field.setCustomValidity(''); delete field.dataset.languageValidation;
    }
  }
  document.addEventListener('input', clearValidation, true);
  document.addEventListener('change', clearValidation, true);
  document.addEventListener('DOMContentLoaded', function () {
    const bar = document.createElement('div');
    bar.dataset.languageSelector = '';
    bar.style.cssText = 'display:flex;justify-content:flex-end;align-items:center;gap:8px;padding:6px 18px;background:#f5f7f2;color:#496b54;font:13px sans-serif';
    const label = document.createElement('label'); label.id = 'language-label'; label.htmlFor = 'food-save-language'; label.textContent = 'Language';
    const select = document.createElement('select'); select.id = 'food-save-language'; select.style.cssText = 'max-width:55vw;min-height:36px;border:1px solid #ccd9ca;border-radius:6px;background:white;color:#30483a;padding:4px 8px;font:inherit';
    for (const [code, name] of [['en','English'],['ja','日本語'],['my','မြန်မာ'],['ne','नेपाली']]) { const option = document.createElement('option'); option.value = code; option.textContent = name; select.append(option); }
    select.value = language;
    select.addEventListener('change', () => setLanguage(select.value));
    bar.append(label, select); document.body.prepend(bar);
    new MutationObserver(records => { for (const record of records) { if (record.type === 'characterData') translateText(record.target); else for (const node of record.addedNodes) apply(node); } }).observe(document.body, { childList: true, subtree: true, characterData: true });
    setLanguage(language);
  });
}());

// Seafox's built-in extension: answers cookie popups with "Accept all" (Ari, #browser 2026-12-19: "I basically always
// accept all cookies, and the popups are annoying"). Firefox 162 dropped its own cookie banner handling, engine included.
// Known consent tools first, by their accept button; then a careful fallback: a box named like a consent popup (or a dialog) that talks about
// cookies, with a button whose whole label is an accept phrase. Runs in every frame (some tools use iframes),
// watches the page for 20 s, and clicks at most 3 times.
"use strict";

(() => {
  const KNOWN = [
    "#onetrust-accept-btn-handler",                                   // OneTrust
    "#CybotCookiebotDialogBodyLevelButtonLevelOptinAllowAll",         // Cookiebot
    "#CybotCookiebotDialogBodyButtonAccept",
    "#didomi-notice-agree-button",                                    // Didomi
    ".qc-cmp2-summary-buttons button[mode='primary']",                // Quantcast
    "#truste-consent-button",                                         // TrustArc
    "button.sp_choice_type_11",                                       // Sourcepoint (in its iframe)
    ".fc-cta-consent",                                                // Google Funding Choices
    ".osano-cm-accept-all",                                           // Osano
    ".cky-btn-accept",                                                // CookieYes
    ".cmplz-btn.cmplz-accept",                                        // Complianz
    ".iubenda-cs-accept-btn",                                         // iubenda
    ".klaro .cm-btn-accept-all", ".klaro .cm-btn-success",            // Klaro
    "#axeptio_btn_acceptAll",                                         // Axeptio
    "[data-tid='banner-accept']",                                     // Termly
    "a[data-cookie-accept-all]", "button[data-cookie-accept-all]",    // Borlabs
    "#cn-accept-cookie",                                              // Cookie Notice (WordPress)
    ".moove-gdpr-infobar-allow-all",                                  // GDPR Cookie Compliance (WordPress)
    "#ketch-banner-button-primary",                                   // Ketch
    "#shopify-pc__banner__btn-accept",                                // Shopify
    "#ccc-notify-accept", "#ccc-recommended-settings",                // Civic
    "#sp-cc-accept",                                                  // Amazon
    "#_evidon-accept-button",                                         // Evidon
    ".cc-window .cc-allow", ".cc-window .cc-dismiss",                 // cookieconsent
    "#consent-page button[name='agree']",                             // Yahoo
  ];
  const SHADOW = [["#usercentrics-root", "[data-testid='uc-accept-all-button']"]];   // Usercentrics
  const PHRASES = new Set([
    "accept all", "accept all cookies", "accept cookies", "accept", "i accept", "accept and close", "accept & close",
    "accept and continue", "accept & continue", "allow all", "allow all cookies", "allow cookies", "allow",
    "agree", "i agree", "agree and close", "agree & close", "agree and continue", "agree & continue", "yes, i agree",
    "ok", "okay", "got it", "consent", "continue with recommended cookies",
    "alle akzeptieren", "akzeptieren", "tout accepter", "accepter", "aceptar todo", "aceptar", "accetta tutto",
    "同意する", "同意", "すべて同意する", "すべて許可", "すべての cookie を受け入れる", "同意して閉じる",
  ]);
  // "Consent" alone also means letting an app into your account, or a medical or billing form: those are never answered here.
  const TOPIC = /cookie|クッキー/i;
  const SIGN_IN = /[?&#](client_id|redirect_uri|response_type|scope|samlrequest)=|oauth|openid|authori[sz]e|\/(login|signin|sso|saml)\b/i;

  const visible = el => el && el.getClientRects().length > 0 && getComputedStyle(el).visibility !== "hidden";
  const label = el => (el.innerText || el.value || el.getAttribute("aria-label") || "").trim().replace(/\s+/g, " ").toLowerCase();

  function known() {
    for (const sel of KNOWN) {
      const el = document.querySelector(sel);
      if (visible(el)) return el;
    }
    for (const [host, sel] of SHADOW) {
      const el = document.querySelector(host)?.shadowRoot?.querySelector(sel);
      if (el) return el;
    }
    return null;
  }

  // Boxes named or labelled like a consent popup (cheap to find; scanning every div's style is slow on a phone).
  const BOXES = ["[id*='cookie' i]", "[class*='cookie' i]", "[id*='consent' i]", "[class*='consent' i]", "[id*='gdpr' i]",
    "[class*='gdpr' i]", "[id*='privacy' i]", "[class*='privacy' i]", "dialog", "[role='dialog']", "[aria-modal='true']"].join(",");
  function banners() {
    const out = [];
    for (const el of document.querySelectorAll(BOXES)) {
      if (out.some(b => b.contains(el)) || !visible(el)) continue;
      const text = el.innerText || "";
      if (text.length < 4000 && TOPIC.test(text)) out.push(el);
    }
    return out;
  }

  function fallback() {
    if (SIGN_IN.test(location.href)) return null;
    const consentPage = /^consent\.(google|youtube)\./.test(location.hostname);
    const places = consentPage ? [document.body] : banners();
    for (const box of places) {
      for (const b of box.querySelectorAll("button, a[role='button'], [role='button'], input[type='button'], input[type='submit']")) {
        if (visible(b) && PHRASES.has(label(b))) return b;
      }
    }
    return null;
  }

  let clicks = 0, pending = false, observer = null;
  function tryOnce() {
    pending = false;
    const el = known() || fallback();
    if (!el) return;
    el.click();
    if (++clicks >= 3 && observer) observer.disconnect();
  }
  function soon() {
    if (pending) return;
    pending = true;
    setTimeout(tryOnce, 300);
  }

  tryOnce();
  observer = new MutationObserver(soon);
  observer.observe(document.documentElement, { childList: true, subtree: true });
  setTimeout(() => observer.disconnect(), 20000);
})();

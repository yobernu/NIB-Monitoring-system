// Applies the saved/system colour theme before React mounts (avoids a light flash in dark mode).
// External file so the strict CSP (script-src 'self') still applies. Reads only the theme preference.
(function () {
  try {
    var pref = window.localStorage.getItem('nib_pref_theme');
    var dark = pref === 'dark' || ((pref === null || pref === 'system') && window.matchMedia('(prefers-color-scheme: dark)').matches);
    if (dark) document.documentElement.classList.add('dark');
  } catch (e) {
    /* storage unavailable: keep the light default */
  }
})();

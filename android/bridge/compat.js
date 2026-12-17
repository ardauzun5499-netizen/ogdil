/* Ögdil eski WebView uyumluluğu (Chrome 87+).
   __ogRgb: bir rengi "r,g,b" ya da "var(--x-rgb)" biçimine çevirir; tools/Compat.java
   sayfadaki --c ve --fc atamalarının yanına bununla --c-rgb / --fc-rgb ekler.
   aspect-ratio desteklemeyen motorlarda, Compat.java'nın --ar ile işaretlediği kutuların
   yüksekliğini genişliklerine göre ayarlar. */
(function () {
  var ctx = null;
  window.__ogRgb = function (v) {
    v = String(v == null ? '' : v).trim();
    var m = /^var\(\s*(--[\w-]+)\s*(?:,([\s\S]*))?\)$/.exec(v);
    if (m) return 'var(' + m[1] + '-rgb' + (m[2] ? ',' + window.__ogRgb(m[2]) : '') + ')';
    if (v === 'inherit' || v === '') return v || 'inherit';
    try {
      ctx = ctx || document.createElement('canvas').getContext('2d');
      ctx.fillStyle = '#000';
      ctx.fillStyle = v;
      var s = String(ctx.fillStyle);
      if (s.charAt(0) === '#') return parseInt(s.substr(1, 2), 16) + ',' + parseInt(s.substr(3, 2), 16) + ',' + parseInt(s.substr(5, 2), 16);
      m = /rgba?\(([^)]+)\)/.exec(s);
      if (m) return m[1].split(',').slice(0, 3).map(function (x) { return x.trim(); }).join(',');
    } catch (e) {}
    return '0,0,0';
  };

  var hasAR = !!(window.CSS && CSS.supports && CSS.supports('aspect-ratio', '1'));
  if (hasAR || !window.ResizeObserver) return;

  var seen = typeof WeakSet === 'function' ? new WeakSet() : null;
  var ro = new ResizeObserver(function (es) { es.forEach(function (e) { fix(e.target); }); });

  function ratio(el) {
    var v = getComputedStyle(el).getPropertyValue('--ar').trim();
    if (!v) return 0;
    var p = v.split('/'), a = parseFloat(p[0]), b = p.length > 1 ? parseFloat(p[1]) : 1;
    return a > 0 && b > 0 ? a / b : 0;
  }

  function fix(el) {
    var r = ratio(el);
    if (!r) {
      if (el.hasAttribute('data-og-ar')) { el.style.height = ''; el.removeAttribute('data-og-ar'); }
      return;
    }
    var w = el.getBoundingClientRect().width;
    if (!w) return;
    var h = w / r, cur = parseFloat(el.style.height) || 0;
    if (Math.abs(cur - h) > 0.5) { el.style.height = h + 'px'; el.setAttribute('data-og-ar', ''); }
  }

  var queued = false;
  function scan() {
    queued = false;
    var sels = (window.__ogAR || []).join(',');
    if (!sels) return;
    var list;
    try { list = document.querySelectorAll(sels); } catch (e) { return; }
    for (var i = 0; i < list.length; i++) {
      var el = list[i];
      if (seen && !seen.has(el)) { seen.add(el); ro.observe(el); }
      fix(el);
    }
  }
  function queue() { if (!queued) { queued = true; requestAnimationFrame(scan); } }

  function start() {
    scan();
    new MutationObserver(queue).observe(document.body, { childList: true, subtree: true, attributes: true, attributeFilter: ['class'] });
    addEventListener('resize', queue);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
  else start();
})();

/* Le mois se remplit : les jours apparaissent un à un, la flamme compte, l'anneau se complète */
(function () {
  var ph = document.querySelector(".stage .phone"); if (!ph) return;
  if (window.matchMedia && matchMedia("(prefers-reduced-motion: reduce)").matches) return;
  var days = [].slice.call(ph.querySelectorAll(".cal i[data-d]")), segs = [].slice.call(ph.querySelectorAll(".streak .ring .s"));
  var n = ph.querySelectorAll(".js-n, .js-n2, .js-n3"), date = document.querySelector(".js-date");
  var fmt = new Intl.DateTimeFormat(document.documentElement.lang, { weekday: "short", day: "numeric", month: "short", year: "numeric" });
  var d = 0;
  function show(k) {
    days.forEach(function (el, i) {
      var on = i < k, today = i === k;
      el.className = on ? "sc " + el.dataset.scene : today ? "td" : "fu";
    });
    for (var j = 0; j < n.length; j++) n[j].textContent = k;
    var lit = Math.round(12 * k / days.length);
    segs.forEach(function (s, i) { s.classList.toggle("on", i < lit); });
    ph.querySelector(".streak img").classList.toggle("off", k === 0);
    if (date) date.textContent = fmt.format(new Date(2027, 0, Math.min(k + 1, days.length)));
  }
  function tick() {
    show(d);
    if (d < days.length) { d++; setTimeout(tick, 260); }
    else { ph.classList.add("done"); setTimeout(function () { ph.classList.remove("done"); d = 0; tick(); }, 3200); }
  }
  tick();
})();

"""Visuels des catalogues d'applis (F-Droid, IzzyOnDroid, Play Store).

Réutilise les maquettes de téléphone du site, puis les photographie avec Playwright :
  fastlane/metadata/android/<langue>/images/phoneScreenshots/1.png … 7.png  (1080 × 1920)
  fastlane/metadata/android/<langue>/images/featureGraphic.png             (1024 × 500)
Lancer : python3 tools/build_store.py
"""
import importlib.util, os, sys, tempfile
from playwright.sync_api import sync_playwright

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
spec = importlib.util.spec_from_file_location('site_builder', os.path.join(ROOT, 'tools', 'build_site.py'))
S = importlib.util.module_from_spec(spec); spec.loader.exec_module(S)   # reconstruit aussi le site
SITE_URL = 'file://' + os.path.join(ROOT, 'site') + '/'   # les maquettes ajoutent « assets/ » elles-mêmes
ASSETS = SITE_URL + 'assets/'

TXT = {
    'fr-FR': dict(t=S.FR, slides=[
        ('Une seconde par jour.', 'Et à la fin, le film de ton année.'),
        ('Filme en un geste.', 'La caméra est déjà cadrée au format de ton film.'),
        ('Garde le meilleur moment.', 'Choisis le passage, recadre au doigt, ajoute une légende.'),
        ("Ton film, jusqu'en 4K.", 'Avec ta musique et la date, en 16:9, 9:16, 1:1 ou 4:5.'),
        ('Sauvegarde gratuite sur ton Google Drive.', 'Automatique, en Wi-Fi. Ou sur ton NAS, ou ton propre serveur.'),
        ("Ta seconde du jour, sur ton écran d'accueil.", 'Le widget te rappelle ta série, puis affiche ta seconde.'),
        ('Fait en Europe. Tes vidéos restent à toi.', ''),
    ], badges=[('🇪🇺', 'Développé en France', 'Pensé dès le départ pour le RGPD.'),
               ('🔒', 'Aucune donnée collectée', "Pas de compte, pas de pub, pas de traqueur."),
               ('☁️', 'Ta sauvegarde, chez toi', 'Ton Google Drive, ton NAS ou ton serveur. Gratuit.'),
               ('💛', 'Logiciel libre', 'Gratuit pour toujours, code ouvert (AGPL).')],
        bk=dict(title='Réglages', card='Sauvegarde', where='Où sauvegarder ?', ok='✓ Google Drive connecté',
                last="Dernière sauvegarde : aujourd'hui, 21:04", wifi='Seulement en Wi-Fi', now='Sauvegarder maintenant',
                drive='Dans ton Google Drive', full='Vidéos entières'),
        tag='Une seconde par jour. Le film de ton année.', free='Gratuit · sans compte · sans pub'),
    'en-US': dict(t=S.EN, slides=[
        ('One second a day.', 'And at the end, the film of your year.'),
        ('Film in one tap.', "The camera is already framed to your film's format."),
        ('Keep the best moment.', 'Pick the moment, crop with a finger, add a caption.'),
        ('Your film, up to 4K.', 'With your music and the date, in 16:9, 9:16, 1:1 or 4:5.'),
        ('Free backup to your Google Drive.', 'Automatic, over Wi-Fi. Or to your NAS, or your own server.'),
        ("Today's second, on your home screen.", 'The widget reminds you of your streak, then shows your second.'),
        ('Made in Europe. Your videos stay yours.', ''),
    ], badges=[('🇪🇺', 'Made in France', 'Designed for the GDPR from day one.'),
               ('🔒', 'No data collected', 'No account, no ads, no trackers.'),
               ('☁️', 'Your backup, your place', 'Your Google Drive, your NAS or your server. Free.'),
               ('💛', 'Free software', 'Free forever, open source (AGPL).')],
        bk=dict(title='Settings', card='Backup', where='Where to back up?', ok='✓ Google Drive connected',
                last='Last backup: today, 9:04 pm', wifi='Wi-Fi only', now='Back up now',
                drive='In your Google Drive', full='Full videos'),
        tag='One second a day. The film of your year.', free='Free · no account · no ads'),
}

BG = ['linear-gradient(170deg,#ff7a4f,#ff5a36 60%,#f04a2a)', '#eaf5fb', '#fff3d6', '#1d1e22',
      'linear-gradient(170deg,#2a86c7,#1f6fa8 70%)', 'linear-gradient(170deg,#ff9a5c,#f25a6a 45%,#233a6b)', '#ffffff']
DARK = {0, 3, 4, 5}   # texte blanc sur ces fonds

CSS = """
html, body { margin: 0; }
.slide { width: 1080px; height: 1920px; overflow: hidden; position: relative; padding: 130px 90px 0; box-sizing: border-box; }
.slide h1 { font: 700 104px/1.0 var(--display); letter-spacing: -.02em; margin: 0; max-width: 900px; }
.slide .sub { font: 400 42px/1.3 var(--body); margin: 34px 0 0; max-width: 880px; opacity: .82; }
.slide.dark { color: #fff; }
.dev { position: absolute; left: 0; right: 0; top: 640px; display: flex; justify-content: center; }
.slide.t2 .dev { top: 760px; }
.dev .z { zoom: 2.6; }
.dev .phone { box-shadow: 0 30px 60px -20px rgba(0,0,0,.45); }
.slide .brand { color: inherit; } .brand { position: absolute; right: 90px; top: 60px; display: flex; gap: 14px; align-items: center; font: 700 34px var(--display); }
.brand img { width: 46px; height: 46px; }
/* écran Sauvegarde */
.bk { background: #f6f5f2; color: var(--ink); }
.bk .status { background: #f6f5f2; color: var(--ink); }
.bk .status .ic { background: rgba(0,0,0,.5); }
.bk h4 { font: 700 18px var(--display); margin: 8px 16px 10px; }
.bk .card { background: #fff; margin: 0 12px 10px; border-radius: 16px; padding: 12px 14px; }
.bk .card b { font: 700 13px var(--display); display: block; margin-bottom: 8px; }
.bk .lab { font-size: 9px; color: var(--muted); }
.bk .sel { margin: 4px 0 8px; border: 1.5px solid var(--deep); border-radius: 10px; padding: 8px 10px; font: 600 11px var(--body); display: flex; justify-content: space-between; }
.bk .ok { color: #1f9d55; font: 700 10.5px var(--body); }
.bk .last { font-size: 9px; color: var(--muted); margin-top: 3px; }
.bk .tg { display: flex; justify-content: space-between; align-items: center; font-size: 10.5px; margin-top: 10px; }
.bk .tg i { width: 30px; height: 17px; border-radius: 9px; background: var(--deep); position: relative; }
.bk .tg i::after { content: ""; position: absolute; right: 2px; top: 2px; width: 13px; height: 13px; border-radius: 50%; background: #fff; }
.bk .btn2 { margin-top: 12px; background: var(--deep); color: #fff; border-radius: 12px; text-align: center; font: 700 11px var(--body); padding: 9px; }
.bk .tree { font-size: 10.5px; line-height: 1.9; }
.bk .tree div { display: flex; gap: 6px; align-items: center; }
.bk .tree .d1 { padding-left: 14px; } .bk .tree .d2 { padding-left: 28px; color: #3b3c42; }
/* badges */
.badges { margin-top: 90px; display: grid; gap: 34px; }
.badge { display: flex; gap: 34px; align-items: center; background: #f6f5f2; border-radius: 40px; padding: 40px 44px; }
.badge .e { font-size: 84px; line-height: 1; }
.badge b { display: block; font: 700 50px/1.1 var(--display); }
.badge span { display: block; font: 400 34px/1.3 var(--body); color: #4a4b52; margin-top: 8px; }
.bigring { position: absolute; left: 50%; bottom: -60px; transform: translateX(-50%); width: 340px; opacity: .12; }
/* bannière */
.fg { width: 1024px; height: 500px; position: relative; overflow: hidden; background: linear-gradient(120deg,#ff7a4f,#ff5a36 55%,#e8472a); color: #fff; display: flex; align-items: center; padding: 0 64px; box-sizing: border-box; }
.fg .l { flex: 1; z-index: 2; }
.fg .logo { display: flex; align-items: center; gap: 18px; font: 700 58px var(--display); }
.fg .logo img { width: 84px; height: 84px; }
.fg h2 { font: 700 40px/1.1 var(--display); margin: 26px 0 0; max-width: 470px; }
.fg p { font: 600 22px var(--body); margin: 18px 0 0; opacity: .9; }
.fg .mosaic { position: absolute; right: -40px; top: -30px; width: 470px; display: grid; grid-template-columns: repeat(7, 1fr); gap: 8px; transform: rotate(-8deg); }
.fg .mosaic i { aspect-ratio: .75; border-radius: 9px; box-shadow: 0 6px 14px -6px rgba(0,0,0,.35); }
"""


def backup_phone(b):
    return f'''<div class="phone"><div class="scr bk">
  <div class="status"><span>9:41</span><span class="ic"></span></div>
  <h4>{b['title']}</h4>
  <div class="card"><b>💾 {b['card']}</b>
    <div class="lab">{b['where']}</div>
    <div class="sel"><span>☁️ Google Drive</span><span>▾</span></div>
    <div class="ok">{b['ok']}</div>
    <div class="last">{b['last']}</div>
    <div class="tg"><span>{b['wifi']}</span><i></i></div>
    <div class="btn2">{b['now']}</div>
  </div>
  <div class="card"><b>📂 {b['drive']}</b>
    <div class="tree">
      <div>📁 OpenSecond</div>
      <div class="d1">📁 2027</div>
      <div class="d2">🎞️ 2027-01-24.mp4</div>
      <div class="d2">🎞️ 2027-01-25.mp4</div>
      <div class="d2">🖼️ 2027-01-26.jpg</div>
      <div class="d1">📁 {b['full']}</div>
      <div class="d1">📄 projets.json</div>
    </div>
  </div>
</div></div>'''


def slides(lang):
    d = TXT[lang]; t = d['t']; a = ASSETS; r = SITE_URL
    phones = [S.phone_agenda(t, r), S.phone_camera(t, r), S.phone_editor(t, r), S.phone_film(t, r),
              backup_phone(d['bk']), S.widget(t, r), None]
    out = []
    for i, ((h, sub), ph) in enumerate(zip(d['slides'], phones)):
        cls = 'slide' + (' dark' if i in DARK else '') + (' t2' if len(h) > 30 else '')
        logo = 'logo.svg'
        body = f'<div class="dev"><div class="z">{ph.replace("phone sm", "phone")}</div></div>' if ph else (
            '<div class="badges">' + ''.join(f'<div class="badge"><div class="e">{e}</div><div><b>{bt}</b><span>{bs}</span></div></div>'
                                             for e, bt, bs in d['badges']) + '</div>'
            f'<img class="bigring" src="{a}logo.svg" alt="">')
        out.append(f'''<div class="{cls}" style="background:{BG[i]}">
  <div class="brand"><img src="{a}{logo}" alt="">OpenSecond</div>
  <h1>{h}</h1>{f'<p class="sub">{sub}</p>' if sub else ''}{body}</div>''')
    return out


def feature(lang):
    d = TXT[lang]; a = ASSETS
    import random
    rnd = random.Random(7)
    scenes = ['sunset', 'sea', 'forest', 'night', 'snow', 'coffee', 'beach', 'flowers', 'city', 'field', 'lake', 'party']
    tiles = ''.join(f'<i class="sc {rnd.choice(scenes)}"></i>' for _ in range(49))
    return f'''<div class="fg"><div class="l"><div class="logo"><img src="{a}logo-blanc.svg" alt="">OpenSecond</div>
  <h2>{d['tag']}</h2><p>{d['free']}</p></div><div class="mosaic">{tiles}</div></div>'''


def html(body):
    return f'''<!DOCTYPE html><html><head><meta charset="utf-8"><link rel="stylesheet" href="{ASSETS}site.css">
<style>{CSS}</style></head><body>{body}</body></html>'''


def main():
    with sync_playwright() as p, tempfile.TemporaryDirectory() as tmp:
        b = p.chromium.launch()
        for lang in TXT:
            dest = os.path.join(ROOT, 'fastlane', 'metadata', 'android', lang, 'images')
            os.makedirs(os.path.join(dest, 'phoneScreenshots'), exist_ok=True)
            jobs = [(s, os.path.join(dest, 'phoneScreenshots', f'{i + 1}.png'), 1080, 1920) for i, s in enumerate(slides(lang))]
            jobs.append((feature(lang), os.path.join(dest, 'featureGraphic.png'), 1024, 500))
            for body, out, w, h in jobs:
                f = os.path.join(tmp, 'p.html'); open(f, 'w').write(html(body))
                pg = b.new_page(viewport={'width': w, 'height': h})
                pg.emulate_media(reduced_motion='reduce')
                pg.goto('file://' + f); pg.wait_for_timeout(500)
                pg.screenshot(path=out, clip={'x': 0, 'y': 0, 'width': w, 'height': h})
                pg.close()
        b.close()
    print('visuels construits')


if __name__ == '__main__':
    main()

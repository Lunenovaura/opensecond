# Construit le site (site/index.html et site/en/index.html) : python3 tools/build_site.py
import os, re, random
HERE = os.path.dirname(os.path.abspath(__file__))
SITE = os.path.join(HERE, '..', 'site')
RING = open(os.path.join(HERE, 'ring_paths.txt')).read()
ONE = open(os.path.join(HERE, 'one_s.txt')).read()
APK = 'https://github.com/Lunenovaura/opensecond/releases/latest/download/OpenSecond.apk'
GH = 'https://github.com/Lunenovaura/opensecond'


def ring(n, cls=''):
    paths = re.sub(r'class="s s(\d+)"', lambda m: f'class="s{" on" if int(m.group(1)) < n else ""}"', RING)
    return f'<svg viewBox="8 8 84 84" aria-hidden="true" class="ring {cls}">{paths}<path class="one" d="{ONE}"/></svg>'


# Petites scènes dessinées en CSS : elles jouent le rôle des vignettes de secondes
SCENES = ['sunset', 'sea', 'forest', 'night', 'snow', 'coffee', 'beach', 'flowers', 'city', 'field', 'lake', 'party']


def cal(days_done=31, today=None, total=31, seed=4):
    random.seed(seed)
    cells = ''
    offset = 4  # 1er janvier 2027 = vendredi
    cells += '<i class="e"></i>' * offset
    for d in range(1, total + 1):
        scene = random.choice(SCENES)
        cells += f'<i class="sc {scene}" data-scene="{scene}" data-d="{d}"><b>{d}</b><u></u></i>'
    return cells


def phone_agenda(t, a, accent='#FF5A36', project=None, done=31):
    p = project or t['month_proj']
    letters = ''.join(f'<span>{x}</span>' for x in t['week'])
    return f'''<div class="phone" style="--a:{accent}"><div class="scr">
  <div class="status"><span>9:41</span><span class="ic"></span></div>
  <div class="band"><img src="{a}assets/logo-blanc.svg" alt=""><span>OpenSecond</span></div>
  <div class="pager"><span class="ar">‹</span>
    <div class="streak"><img src="{a}assets/flamme.svg" alt="">
      <div class="st"><small>{p}</small><strong><span class="js-n">{done}</span><em>{t['streak']}</em></strong><span class="js-rec">{t['record']}</span></div>
      <div class="rb">{ring(12)}<span><span class="js-n2">{done}</span>/31</span></div></div>
    <span class="ar">›</span></div>
  <div class="dots"><i class="on"></i><i></i><i></i><b>+</b></div>
  <div class="month"><strong>{t['month']}</strong><span><span class="js-n3">{done}</span> / 31 {t['days']}</span></div>
  <div class="wk">{letters}</div>
  <div class="cal">{cal(done)}</div>
  <div class="fab"><svg viewBox="0 0 24 24"><path d="M9 4 7.2 6H4a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-3.2L15 4H9zm3 4.5A4.5 4.5 0 1 1 7.5 13 4.5 4.5 0 0 1 12 8.5zm0 2A2.5 2.5 0 1 0 14.5 13 2.5 2.5 0 0 0 12 10.5z"/></svg></div>
  <nav class="tabs"><span class="on"><i>▦</i>{t['tabs'][0]}</span><span><i>▶</i>{t['tabs'][1]}</span><span><i>⚙</i>{t['tabs'][2]}</span></nav>
</div></div>'''


def phone_camera(t, a):
    return f'''<div class="phone sm"><div class="scr cam">
  <div class="view sc beach"></div>
  <div class="frame"></div>
  <div class="tag">{t['cam_tag']}</div>
  <div class="rec"><i></i></div>
  <div class="modes"><span class="on">{t['video']}</span><span>{t['photo']}</span></div>
</div></div>'''


def phone_editor(t, a):
    strip = ''.join(f'<i class="sc {s}"></i>' for s in ['sea', 'sea', 'beach', 'beach', 'sunset', 'sunset', 'sunset', 'night', 'night', 'night'])
    return f'''<div class="phone sm"><div class="scr ed">
  <div class="bar2">‹ <span>{t['ed_title']}</span></div>
  <div class="pv sc sunset"><span class="hand">✋</span></div>
  <div class="strip">{strip}<b></b></div>
  <p>{t['ed_hint']}</p>
  <div class="chips2"><span class="on">{t['fit'][0]}</span><span>{t['fit'][1]}</span><span>{t['fit'][2]}</span></div>
  <div class="save">{t['save']}</div>
</div></div>'''


def phone_film(t, a):
    return f'''<div class="phone sm"><div class="scr fm">
  <div class="bar2"><span>{t['tabs'][1]}</span></div>
  <div class="player sc field"><span class="play">▶</span><span class="date">{t['film_date']}</span></div>
  <div class="row2"><strong>{t['film_len']}</strong></div>
  <div class="chips2"><span class="on">{t['proj']}</span><span>{t['this_month']}</span></div>
  <div class="chips2"><span class="on">16:9</span><span>9:16</span><span>1:1</span><span>4:5</span></div>
  <div class="save">{t['create']}</div>
</div></div>'''


def widget(t, a):
    icon = lambda g, bg, lab: f'<span class="app"><i style="background:{bg}">{g}</i><small>{lab}</small></span>'
    apps = ''.join(icon(g, bg, lab) for g, bg, lab in t['w_apps'])
    dock = ''.join(f'<i style="background:{bg}">{g}</i>' for g, bg in [
        ('<svg viewBox="0 0 24 24"><path d="M6.6 10.8a15 15 0 0 0 6.6 6.6l2.2-2.2a1 1 0 0 1 1-.25 11.4 11.4 0 0 0 3.6.6 1 1 0 0 1 1 1V20a1 1 0 0 1-1 1A17 17 0 0 1 3 4a1 1 0 0 1 1-1h3.5a1 1 0 0 1 1 1c0 1.25.2 2.45.57 3.57a1 1 0 0 1-.25 1z"/></svg>', 'linear-gradient(#5fd87a,#2fb350)'),
        ('<svg viewBox="0 0 24 24"><path d="M4 4h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H8l-4 4V6a2 2 0 0 1 2-2z"/></svg>', 'linear-gradient(#6ee07f,#22b24c)'),
        ('<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="9" fill="none" stroke="#fff" stroke-width="2"/><path d="M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18M3 12h18"/></svg>', 'linear-gradient(#5cb4ff,#1f6fe0)'),
    ]) + f'<i class="os"><img src="{a}assets/logo-blanc.svg" alt=""></i>'
    return f'''<div class="phone home-phone"><div class="scr hs">
  <div class="status"><span>9:41</span><span class="ic"></span></div>
  <div class="hs-grid">
    <div class="w-done sc sunset"><span class="w-bar"><b>✓ {t['proj']}</b>🔥 26 {t['d']} · 26 / 365</span></div>
    <div class="w-todo"><div class="w-ring">{ring(1)}<img src="{a}assets/flamme.svg" alt=""></div><b>{t['proj']}</b><span>25 / 365 {t['days']}</span>
      <strong>{t['w_warn']}</strong><i>+</i></div>
    {apps}
  </div>
  <div class="hs-dots"><i class="on"></i><i></i><i></i></div>
  <div class="dock">{dock}</div>
</div></div>'''


def page(t, a):
    steps = [phone_camera(t, a), phone_editor(t, a), phone_film(t, a)]
    steps_html = ''.join(f'<li><div class="shot">{steps[i]}</div><h3>{h}</h3><p>{p}</p></li>' for i, (h, p) in enumerate(t['steps']))
    stories = ''.join(f'''<article class="story" style="--c:{c}"><div class="pic sc {scene}"></div>
      <div class="meta">{ring(n)}<div><b>{name}</b><span>{days}</span></div></div><p>{line}</p></article>'''
                      for name, c, days, n, scene, line in t['stories'])
    edit = ''.join(f'<li>{x}</li>' for x in t['edit'])
    where = ''.join(f'<li><span>{i}</span><div><strong>{h}</strong><p>{p}</p></div></li>' for i, h, p in t['where'])
    faq = ''.join(f'<details><summary>{q}</summary><p>{r}</p></details>' for q, r in t['faq'])
    n = t['nav']
    return f'''<!DOCTYPE html>
<html lang="{t['lang']}">
<head>
<meta charset="utf-8">
<meta name="google-site-verification" content="A7SJNoVyPXur9zr2MIMFhcp9dIZ-qFGEq7dFewshpps" />
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{t['title']}</title>
<meta name="description" content="{t['desc']}">
<meta property="og:title" content="{t['title']}">
<meta property="og:description" content="{t['desc']}">
<meta property="og:image" content="https://lunenovaura.github.io/opensecond/assets/og.png">
<link rel="icon" href="{a}assets/favicon.svg" type="image/svg+xml">
<link rel="icon" href="{a}assets/favicon.ico" sizes="any">
<link rel="apple-touch-icon" href="{a}assets/apple-touch-icon-180.png">
<link rel="alternate" hreflang="fr" href="https://lunenovaura.github.io/opensecond/">
<link rel="alternate" hreflang="en" href="https://lunenovaura.github.io/opensecond/en/">
<link rel="stylesheet" href="{a}assets/site.css">
</head>
<body>
<header class="wrap top">
  <a class="brand" href="./"><img src="{a}assets/logo.svg" alt=""><span>Open<b>Second</b></span></a>
  <nav><a href="#comment">{n[0]}</a><a href="#projets">{n[1]}</a><a href="#comparatif">{t['vs_nav']}</a><a href="#vie-privee">{n[2]}</a><a href="#questions">{n[3]}</a>
    <a class="lang" href="{t['other']}">{t['other_label']}</a></nav>
</header>
<main>
<div class="hero-bg"><section class="wrap hero">
  <h1>{t['h1a']}<span>{t['h1b']}</span></h1>
  <p class="lead">{t['lead']}</p>
  <div class="actions"><a class="btn main" href="{APK}">{t['cta']}</a><a class="btn alt" href="{GH}">{t['gh']}</a></div>
  <p class="small">{t['note']}</p>
  <figure class="stage">{phone_agenda(t, a)}<figcaption class="js-date">{t['stamp']}</figcaption></figure>
</section></div>

<section class="band-year"><div class="wrap">
  <h2>{t['year_h']}</h2><p>{t['year_p']}</p>
  <div class="yeargrid">{''.join(f'<i class="sc {SCENES[(k * 7) % len(SCENES)]}"></i>' for k in range(84))}</div>
</div></section>

<section class="steps" id="comment"><div class="wrap"><h2>{t['steps_h']}</h2><ol>{steps_html}</ol></div></section>

<section class="stories" id="projets"><div class="wrap"><h2>{t['proj_h']}</h2><p class="intro">{t['proj_p']}</p>
  <div class="storyrow">{stories}</div></div></section>

<section class="widget-sec"><div class="wrap split">
  <div><h2>{t['w_h']}</h2><p>{t['w_p']}</p></div>{widget(t, a)}
</div></section>

<section class="more"><div class="wrap"><h2>{t['edit_h']}</h2><ul>{edit}</ul></div></section>

<section class="home" id="vie-privee"><div class="wrap cols"><div><h2>{t['home_h']}</h2><p>{t['home_p']}</p>
  <ul class="promises">{''.join(f'<li>{x}</li>' for x in t['promises'])}</ul></div><ul class="where">{where}</ul></div></section>

<section class="versus" id="comparatif"><div class="wrap"><h2>{t['vs_h']}</h2><p class="intro">{t['vs_p']}</p>
  <div class="tbl"><table><thead><tr><th></th><th class="us">OpenSecond</th><th>1 Second Everyday</th></tr></thead><tbody>
  {''.join(f'<tr><th scope="row">{lab}</th><td class="us y"><span aria-label="{t["yes"]}">✓</span></td><td class="{v}">' + {"y": f'<span aria-label="{t["yes"]}">✓</span>', "n": f'<span aria-label="{t["no"]}">✕</span>', "p": f'<span class="paid" title="{t["paid"]}" aria-label="{t["paid"]}">$</span>'}[v] + '</td></tr>' for lab, v in t['vs_rows'])}
  </tbody><tfoot><tr><th scope="row">{t['vs_price']}</th><td class="us"><b>{t['vs_free']}</b></td><td><b>{t['vs_cost']}</b><small><span class="paid">$</span> {t['vs_costnote']}</small></td></tr></tfoot></table></div>
  <p class="small fine">{t['vs_note']}</p></div></section>

<section class="faq" id="questions"><div class="wrap"><h2>{t['faq_h']}</h2><div class="qs">{faq}</div></div></section>

<section class="get" id="telecharger"><div class="wrap">
  <div class="getcard">
    <div class="getmain"><h2>{t['get_h']}</h2><p>{t['get_p']}</p>
      <a class="btn main big" href="{APK}">{t['cta']}</a>
      <p class="stores-h">{t['stores_h']}</p>
      <ul class="stores"><li class="on"><a href="https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://add/https://github.com/Lunenovaura/opensecond"><b>Obtainium</b><span>{t["avail"]}</span></a></li>{''.join(f'<li><b>{name}</b><span>{t["soon"]}</span></li>' for name in ['F-Droid', 'Google Play'])}</ul>
    </div>
    <figure class="qr"><img src="{a}assets/qr-apk.svg" alt="{t['qr_alt']}"></figure>
  </div>
  <div class="kofi"><img src="{a}assets/flamme.svg" alt="">
    <div><h3>{t['kofi_h']}</h3><p>{t['kofi']}</p></div>
    <a class="btn kofi-btn" href="https://ko-fi.com/opensecond">☕ {t['kofi_b']}</a></div>
</div></section>
</main>
<footer><div class="wrap"><span>{t['rights']}</span><nav><a href="{t['foot'][1]}">{t['foot'][0]}</a><a href="{GH}">{t['foot'][2]}</a><a href="{GH}/blob/main/LICENSE">{t['foot'][3]}</a><a href="{t['other']}">{t['other_label']}</a></nav></div></footer>
<script src="{a}assets/anim.js"></script>
</body>
</html>
'''


FR = dict(
    lang='fr', other='en/', other_label='English', title='OpenSecond — Une seconde par jour, pour toujours',
    desc="Appli Android libre et gratuite : filme une seconde par jour et regarde ton année comme un film. Sans compte, sans pub, tes souvenirs restent chez toi.",
    nav=('Comment ça marche', 'Projets', 'Vie privée', 'Questions'),
    h1a='Le film de ta vie,', h1b='une seconde par jour.',
    lead="Garde une seconde de chaque journée : un rire, un paysage, un plat, un moment banal. À la fin de l'année, de l'été ou du voyage, OpenSecond en fait un film.",
    cta='Télécharger pour Android', gh='Le code sur GitHub', note='Pour Android 10 et plus. Gratuite, sans compte, sans publicité.',
    stamp='Dimanche 31 janvier 2027', streak="jours d'affilée", record='Record : 31 · un mois complet', proj='Année 2027', month_proj='Janvier 2027',
    month='Janvier 2027', days='jours', d='j', week=['L', 'M', 'M', 'J', 'V', 'S', 'D'], tabs=('Agenda', 'Film', 'Réglages'),
    year_h='Un journal vidéo pour cette année. Et toutes les suivantes.',
    year_p="Chaque case, c'est un jour. Une seconde suffit pour qu'il te revienne en mémoire : l'odeur du café, le bruit de la mer, le rire de quelqu'un.",
    steps_h='Trois gestes, tous les jours.',
    steps=[('Filme.', "La caméra de l'appli est déjà cadrée au format de ton film. Ou choisis une vidéo ou une photo prise ce jour-là dans ta galerie."),
           ('Garde ta seconde.', "Fais glisser le cadre orange sur le moment à garder, recadre au doigt, ajoute une légende."),
           ('Regarde ton film.', "OpenSecond monte tout, avec ta musique et la date sur les images, au format de ton choix.")],
    cam_tag='Cadre du film 16:9', video='Vidéo', photo='Photo', ed_title='Seconde du mardi 26 janvier',
    ed_hint="Fais glisser le cadre orange sur le passage à garder.", fit=('Par défaut', 'Fond noir', 'Fond flouté'), save='Enregistrer',
    film_date='mar. 26 janv. 2027', film_len='26 séquences · 0 min 26 s', this_month='Ce mois-ci', create='Créer le film',
    proj_h='Un projet pour chaque histoire.',
    proj_p="Une année complète par défaut, mais aussi un été, un voyage, un mois ou la première année d'un bébé. Chaque projet a sa couleur, et on passe de l'un à l'autre d'un glissement de doigt.",
    stories=[('Année 2027', '#FF5A36', '365 jours', 1, 'city', "Le projet de départ : une année entière, jour après jour."),
             ('Sa première année', '#4FA3D1', '365 jours', 5, 'flowers', "De la maternité à la première bougie, un an dans un film de six minutes."),
             ('Été 2026', '#E8A200', '94 jours', 12, 'beach', "Les vacances, les apéros, les orages : tout l'été, sans rien oublier."),
             ('Février 2027', '#2E9E6A', '28 jours', 9, 'snow', "Un mois, un défi : une seconde par jour, et on enchaîne sur le suivant."),
             ('Tour de Bretagne', '#7A5AD8', '15 jours', 12, 'sea', "Quinze jours de route, quinze secondes. Le film du voyage est prêt au retour.")],
    w_apps=[('<svg viewBox="0 0 24 24"><path d="M9 4 7.2 6H4a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-3.2L15 4zm3 4.5A4.5 4.5 0 1 1 7.5 13 4.5 4.5 0 0 1 12 8.5z"/></svg>', 'linear-gradient(#9aa0ab,#5d626c)', 'Appareil'),
            ('<svg viewBox="0 0 24 24"><path d="M12 2c1 3 1 5 0 8-1-3-1-5 0-8zm0 20c-1-3-1-5 0-8 1 3 1 5 0 8zM2 12c3-1 5-1 8 0-3 1-5 1-8 0zm20 0c-3 1-5 1-8 0 3-1 5-1 8 0z"/></svg>', 'linear-gradient(#ffd36e,#ff8a3d)', 'Photos'),
            ('<svg viewBox="0 0 24 24"><path d="M7 3v2M17 3v2"/><rect x="3" y="5" width="18" height="16" rx="3"/></svg>', 'linear-gradient(#fff,#e9e9ee)', 'Agenda'),
            ('<svg viewBox="0 0 24 24"><circle cx="9" cy="10" r="4"/><path d="M8 20h10a4 4 0 0 0 0-8 6 6 0 0 0-11 2 3 3 0 0 0 1 6z"/></svg>', 'linear-gradient(#79c6f5,#2e7fd6)', 'Météo'),
            ('<svg viewBox="0 0 24 24"><path d="M9 18V6l11-2v12"/><circle cx="6" cy="18" r="3"/><circle cx="17" cy="16" r="3"/></svg>', 'linear-gradient(#ff7a8a,#f0364f)', 'Musique'),
            ('<svg viewBox="0 0 24 24"><path d="M12 2a7 7 0 0 0-7 7c0 5 7 13 7 13s7-8 7-13a7 7 0 0 0-7-7zm0 9.5A2.5 2.5 0 1 1 14.5 9 2.5 2.5 0 0 1 12 11.5z"/></svg>', 'linear-gradient(#8fe0a4,#38b36b)', 'Plans'),
            ('<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="9" fill="none" stroke="#fff" stroke-width="2.2"/><path d="M11 7h2v5.5l3.5 2-1 1.7-4.5-2.6z"/></svg>', 'linear-gradient(#3a3d46,#15161a)', 'Horloge'),
            ('<svg viewBox="0 0 24 24"><path d="M5 4h14v16l-7-4-7 4z"/></svg>', 'linear-gradient(#ffb457,#f08a1c)', 'Notes')],
    stores_h='Aussi sur :', soon='Bientôt', avail='Disponible', kofi_h='Tu aimes OpenSecond ?',
    w_h='Ta seconde du jour, sur ton écran d\'accueil.',
    w_p="Tant que tu n'as rien filmé, le widget te rappelle ta série et te propose un bouton pour filmer. Une fois ta seconde enregistrée, c'est elle qui s'affiche.",
    w_warn="ta flamme s'éteint à minuit",
    edit_h='Tout ce qu\'il faut, rien de plus.',
    edit=["La bande d'images pour choisir le moment exact", "Le cadrage au doigt : glisser, pincer, tourner", "Fond noir ou fond flouté quand la vidéo n'a pas le format du film",
          "Un zoom lent ou un défilement sur les photos", "Le son d'une seconde mis en avant, la musique baisse dessous", "Ta musique, avec fondus au début et à la fin",
          "La date ou la légende sur les images, avec tes polices", "Export en 16:9, 9:16, carré ou 4:5, jusqu'à 1080p", "Des séquences de 1 à 10 secondes",
          "Des notifications surprise, et un rappel avant que ta flamme s'éteigne", "En français, anglais, espagnol, portugais, allemand et italien", "Thème clair ou sombre"],
    home_h='Tes souvenirs restent chez toi.',
    home_p="Tes secondes sont rangées sur ton téléphone, dans un format ouvert lisible sans l'appli. Pour la sauvegarde, c'est toi qui choisis où elles vont.",
    promises=['Pas de compte à créer.', 'Pas de publicité, pas de pistage.', 'Aucune donnée envoyée au projet.', 'Logiciel libre : le code est public.'],
    where=[('☁️', 'Google Drive', "OpenSecond ne voit que son propre dossier, jamais le reste de ton Drive. Marche même sans les services Google."),
           ('🖥️', 'Ton serveur à la maison', "Le petit serveur OpenSecond (Docker), pour toute la famille. On connecte son téléphone avec un QR code."),
           ('🗄️', 'Ton NAS', "Synology, QNAP, Nextcloud… en WebDAV : une copie de ton dossier OpenSecond, rangée pareil."),
           ('♻️', 'Nouveau téléphone ?', "Reconnecte ta sauvegarde : secondes, légendes, cadrages, projets et réglages reviennent.")],
    vs_h='OpenSecond ou 1 Second Everyday ?',
    vs_p="1 Second Everyday (1SE) a inventé le genre, et c'est une belle appli. Voici ce que chacune propose, fonction par fonction.",
    vs_nav='Comparatif', vs_free='Gratuit, pour toujours', vs_price='Prix', vs_cost='49,99 $ par an', vs_costnote='= réservé à l\'abonnement Pro', paid='Payant (1SE Pro)', yes='oui', no='non',
    vs_rows=[('Une seconde par jour, calendrier et film', 'y'),
             ("Séquences jusqu'à 10 secondes", 'p'),
             ('Plusieurs projets (un enfant, un voyage…)', 'p'),
             ('Musique dans le film', 'p'),
             ('Export en 4K', 'p'),
             ('Films sans logo ajouté', 'p'),
             ('Sauvegarde en ligne', 'p'),
             ('Sauvegarde chez toi : ton Google Drive, ton serveur ou ton NAS', 'n'),
             ('Sans publicité', 'y'),
             ('Code source ouvert (logiciel libre)', 'n')],
    vs_note="Comparaison faite à partir du site 1se.co, consulté le 1er janvier 2027 ; les offres de 1SE peuvent évoluer. 1 Second Everyday et 1SE sont des marques de 1 Second Everyday, P.B.C., sans lien avec OpenSecond.",
    faq_h='Bonnes questions.',
    faq=[("C'est vraiment gratuit ?", "Oui. OpenSecond est un logiciel libre (licence AGPL), développé sur du temps libre. Pas de version payante, pas de publicité. Si l'appli te plaît, tu peux faire un don."),
         ('Et sur iPhone ?', "Pour l'instant, OpenSecond existe seulement sur Android."),
         ('Mes vidéos sont-elles modifiées ?', "Jamais. Elles restent dans ta galerie. L'appli garde seulement ses secondes, et un lien vers la vidéo d'origine pour rechoisir le moment plus tard."),
         ('Et si je perds mon téléphone ?', "Avec une sauvegarde (Google Drive, ton serveur ou ton NAS), tu récupères tout sur le nouveau téléphone. Sans sauvegarde, tes secondes disparaissent avec lui."),
         ('Et sur F-Droid ou le Play Store ?', "C'est prévu. En attendant, télécharge l'appli ici, ou ajoute-la dans Obtainium pour recevoir les nouvelles versions automatiquement. Chaque nouvelle version s'installe par-dessus la précédente, sans rien perdre.")],
    get_h="Ta première seconde, c'est aujourd'hui.",
    get_p="Télécharge l'appli, ouvre le fichier sur ton téléphone et autorise l'installation. Les nouvelles versions s'installent par-dessus, sans rien perdre.",
    qr='Vise ce code avec ton téléphone.', qr_alt="QR code vers le téléchargement de l'appli",
    kofi="OpenSecond est développée sur du temps libre. Un petit don sur Ko-fi aide à la faire vivre.", kofi_b='Faire un don',
    foot=('Confidentialité', 'confidentialite.html', 'Code source', 'Licence AGPL-3.0'), rights='OpenSecond, logiciel libre.',
)

EN = dict(
    lang='en', other='../', other_label='Français', title='OpenSecond — One second a day. Yours forever.',
    desc="Free and open-source Android app: film one second a day and watch your year as a film. No account, no ads, your memories stay with you.",
    nav=('How it works', 'Projects', 'Privacy', 'Questions'),
    h1a='The film of your life,', h1b='one second a day.',
    lead="Keep one second of every day: a laugh, a view, a meal, an ordinary moment. At the end of the year, the summer or the trip, OpenSecond turns it into a film.",
    cta='Download for Android', gh='Code on GitHub', note='For Android 10 and later. Free, no account, no ads.',
    stamp='Sunday, 31 January 2027', streak='days in a row', record='Record: 31 · a full month', proj='Year 2027', month_proj='January 2027',
    month='January 2027', days='days', d='d', week=['M', 'T', 'W', 'T', 'F', 'S', 'S'], tabs=('Calendar', 'Film', 'Settings'),
    year_h='A video journal for this year. And every year after.',
    year_p="Each square is a day. One second is enough to bring it back: the smell of coffee, the sound of the sea, someone's laugh.",
    steps_h='Three moves, every day.',
    steps=[('Film.', "The app's camera is already framed to your film's format. Or pick a video or photo taken that day from your gallery."),
           ('Keep your second.', "Slide the orange frame onto the moment to keep, reframe with your finger, add a caption."),
           ('Watch your film.', "OpenSecond edits it all together, with your music and the date on screen, in the format you choose.")],
    cam_tag='Film frame 16:9', video='Video', photo='Photo', ed_title='Second of Tuesday 26 January',
    ed_hint="Slide the orange frame onto the part to keep.", fit=('Default', 'Black background', 'Blurred'), save='Save',
    film_date='Tue, 26 Jan 2027', film_len='26 clips · 0 min 26 s', this_month='This month', create='Create the film',
    proj_h='A project for every story.',
    proj_p="A full year by default, but also a summer, a trip, a month or a baby's first year. Each project has its own colour, and you swipe from one to the next.",
    stories=[('Year 2027', '#FF5A36', '365 days', 1, 'city', "The starting project: a whole year, day after day."),
             ('Their first year', '#4FA3D1', '365 days', 5, 'flowers', "From the maternity ward to the first candle: a year in a six-minute film."),
             ('Summer 2026', '#E8A200', '94 days', 12, 'beach', "Holidays, drinks, thunderstorms: the whole summer, nothing forgotten."),
             ('February 2027', '#2E9E6A', '28 days', 9, 'snow', "One month, one challenge: a second a day, then on to the next."),
             ('Brittany road trip', '#7A5AD8', '15 days', 12, 'sea', "Fifteen days on the road, fifteen seconds. The trip film is ready when you're home.")],
    w_apps=[('<svg viewBox="0 0 24 24"><path d="M9 4 7.2 6H4a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-3.2L15 4zm3 4.5A4.5 4.5 0 1 1 7.5 13 4.5 4.5 0 0 1 12 8.5z"/></svg>', 'linear-gradient(#9aa0ab,#5d626c)', 'Camera'),
            ('<svg viewBox="0 0 24 24"><path d="M12 2c1 3 1 5 0 8-1-3-1-5 0-8zm0 20c-1-3-1-5 0-8 1 3 1 5 0 8zM2 12c3-1 5-1 8 0-3 1-5 1-8 0zm20 0c-3 1-5 1-8 0 3-1 5-1 8 0z"/></svg>', 'linear-gradient(#ffd36e,#ff8a3d)', 'Photos'),
            ('<svg viewBox="0 0 24 24"><path d="M7 3v2M17 3v2"/><rect x="3" y="5" width="18" height="16" rx="3"/></svg>', 'linear-gradient(#fff,#e9e9ee)', 'Calendar'),
            ('<svg viewBox="0 0 24 24"><circle cx="9" cy="10" r="4"/><path d="M8 20h10a4 4 0 0 0 0-8 6 6 0 0 0-11 2 3 3 0 0 0 1 6z"/></svg>', 'linear-gradient(#79c6f5,#2e7fd6)', 'Weather'),
            ('<svg viewBox="0 0 24 24"><path d="M9 18V6l11-2v12"/><circle cx="6" cy="18" r="3"/><circle cx="17" cy="16" r="3"/></svg>', 'linear-gradient(#ff7a8a,#f0364f)', 'Music'),
            ('<svg viewBox="0 0 24 24"><path d="M12 2a7 7 0 0 0-7 7c0 5 7 13 7 13s7-8 7-13a7 7 0 0 0-7-7zm0 9.5A2.5 2.5 0 1 1 14.5 9 2.5 2.5 0 0 1 12 11.5z"/></svg>', 'linear-gradient(#8fe0a4,#38b36b)', 'Maps'),
            ('<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="9" fill="none" stroke="#fff" stroke-width="2.2"/><path d="M11 7h2v5.5l3.5 2-1 1.7-4.5-2.6z"/></svg>', 'linear-gradient(#3a3d46,#15161a)', 'Clock'),
            ('<svg viewBox="0 0 24 24"><path d="M5 4h14v16l-7-4-7 4z"/></svg>', 'linear-gradient(#ffb457,#f08a1c)', 'Notes')],
    stores_h='Also on:', soon='Soon', avail='Available', kofi_h='Enjoying OpenSecond?',
    w_h='Today\'s second, on your home screen.',
    w_p="Until you've filmed something, the widget reminds you of your streak and gives you a button to film. Once your second is saved, it shows up right there.",
    w_warn='your flame goes out at midnight',
    edit_h='Everything you need, nothing more.',
    edit=["A film strip to pick the exact moment", "Frame with your finger: drag, pinch, rotate", "Black or blurred background when a video doesn't fit the format",
          "A slow zoom or pan on photos", "Highlight the sound of a second, the music dips underneath", "Your music, with fade in and fade out",
          "The date or caption on screen, with your own fonts", "Export in 16:9, 9:16, square or 4:5, up to 1080p", "Clips from 1 to 10 seconds",
          "Surprise notifications, and a reminder before your flame goes out", "In English, French, Spanish, Portuguese, German and Italian", "Light or dark theme"],
    home_h='Your memories stay with you.',
    home_p="Your seconds live on your phone, in an open format you can read without the app. For backups, you choose where they go.",
    promises=['No account to create.', 'No ads, no tracking.', 'No data sent to the project.', 'Free software: the code is public.'],
    where=[('☁️', 'Google Drive', "OpenSecond only sees its own folder, never the rest of your Drive. Works even without Google services."),
           ('🖥️', 'Your home server', "The small OpenSecond server (Docker), for the whole family. Connect a phone by scanning a QR code."),
           ('🗄️', 'Your NAS', "Synology, QNAP, Nextcloud… over WebDAV: a copy of your OpenSecond folder, same layout."),
           ('♻️', 'New phone?', "Reconnect your backup: seconds, captions, framing, projects and settings come back.")],
    vs_h='OpenSecond or 1 Second Everyday?',
    vs_p="1 Second Everyday (1SE) invented the genre, and it's a lovely app. Here is what each one offers, feature by feature.",
    vs_nav='Compare', vs_free='Free, forever', vs_price='Price', vs_cost='$49.99 a year', vs_costnote='= Pro subscription only', paid='Paid (1SE Pro)', yes='yes', no='no',
    vs_rows=[('One second a day, calendar and film', 'y'),
             ('Clips up to 10 seconds', 'p'),
             ('Several projects (a child, a trip…)', 'p'),
             ('Music in the film', 'p'),
             ('4K export', 'p'),
             ('Films without added branding', 'p'),
             ('Cloud backup', 'p'),
             ('Backup you own: your Google Drive, server or NAS', 'n'),
             ('No ads', 'y'),
             ('Open source (free software)', 'n')],
    vs_note="Comparison based on the 1se.co website, checked on 1 January 2027; 1SE's offers may change. 1 Second Everyday and 1SE are trademarks of 1 Second Everyday, P.B.C., not affiliated with OpenSecond.",
    faq_h='Good questions.',
    faq=[('Is it really free?', "Yes. OpenSecond is free software (AGPL licence), built in spare time. No paid tier, no ads. If you like it, you can make a donation."),
         ('What about iPhone?', "For now, OpenSecond is Android only."),
         ('Are my videos changed?', "Never. They stay in your gallery. The app only keeps its seconds, plus a link to the original video so you can re-pick the moment later."),
         ('What if I lose my phone?', "With a backup (Google Drive, your server or your NAS), you get everything back on the new phone. Without one, your seconds are lost with it."),
         ('What about F-Droid or the Play Store?', "It's planned. In the meantime, download the app here, or add it to Obtainium to get new versions automatically. Each new version installs over the previous one, without losing anything.")],
    get_h='Your first second is today.',
    get_p="Download the app, open the file on your phone and allow the installation. New versions install over the previous one, without losing anything.",
    qr='Point your phone at this code.', qr_alt='QR code to download the app',
    kofi="OpenSecond is built in spare time. A small donation on Ko-fi helps keep it going.", kofi_b='Donate',
    foot=('Privacy', 'privacy.html', 'Source code', 'AGPL-3.0 licence'), rights='OpenSecond, free software.',
)

open(os.path.join(SITE, 'index.html'), 'w').write(page(FR, ''))
open(os.path.join(SITE, 'en', 'index.html'), 'w').write(page(EN, '../'))
print('site construit')

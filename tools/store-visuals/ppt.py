import sys
from pptx import Presentation
from pptx.util import Emu, Pt
from pptx.dml.color import RGBColor
S,OUT=sys.argv[1],sys.argv[2]
p=Presentation(); p.slide_width=Emu(12192000); p.slide_height=Emu(6858000)
W=p.slide_width
def bg(s):
    f=s.background.fill; f.solid(); f.fore_color.rgb=RGBColor(5,8,13)
def txt(s,x,y,w,h,t,size=14,bold=False,color=(243,246,251)):
    tb=s.shapes.add_textbox(Emu(x),Emu(y),Emu(w),Emu(h)); tf=tb.text_frame; tf.word_wrap=True
    for i,line in enumerate(t.split('\n')):
        para=tf.paragraphs[0] if i==0 else tf.add_paragraph()
        r=para.add_run(); r.text=line; r.font.size=Pt(size); r.font.bold=bold; r.font.color.rgb=RGBColor(*color); r.font.name='Arial'
        para.space_after=Pt(4)
blank=p.slide_layouts[6]
s=p.slides.add_slide(blank); bg(s)
txt(s,700000,1500000,10800000,900000,'TVPlayer One 4.1.0',44,True)
txt(s,700000,2500000,10800000,2500000,"UI description / Description de l'interface\nSamsung Smart TV (Tizen 5.5+)\nLa Plateforme · contact@laplateforme.ma\n\nMedia player for the user's own playlists. No content is provided.\nTest screens use free test patterns only.",18,False,(201,212,224))
s=p.slides.add_slide(blank); bg(s)
txt(s,600000,400000,11000000,600000,'Remote control keys / Touches de la télécommande',26,True)
keys=[('Arrows / Flèches','Move focus. Full-screen live TV: Up/Down = next/previous channel, Left = menu (favourite, tracks, guide, diagnostic), Right = info banner.'),
('OK / Enter','Select. Full-screen live TV: opens the channel list.'),
('Return / Retour','Previous screen. On the home screen: exit confirmation "Quit TVPlayer One?". Long press is not captured.'),
('Exit','Exit confirmation.'),
('0-9','Direct channel number entry in live TV.'),
('Play / Pause / Stop','Playback control. Stop returns to the previous screen.'),
('FF / RW, Left / Right','Movies and episodes: forward 30 s / back 10 s.'),
('CH+ / CH-','Full-screen live TV: next / previous channel. In lists: page up / page down.'),
('Yellow / Jaune','Add or remove a favourite.'),
('Blue / Bleu, Guide','TV guide.'),
('Info','Programme information banner.')]
y=1150000
for k,d in keys:
    txt(s,600000,y,3000000,420000,k,15,True,(69,195,255)); txt(s,3700000,y,8000000,420000,d,15); y+=440000
screens=[('01-accueil-premier-lancement','First launch: add a playlist','Choose M3U link, Xtream Codes or portal. The user types their own source with the on-screen keyboard. Device ID and phone setup (QR) are shown on the left.','Up/Down: choose source type · OK: open form · Return: exit confirmation'),
('03-choix-du-mode','Mode choice','Three ways to use the app: Simple, Advanced, Receiver. Can be changed later in Settings.','Left/Right: choose · OK: confirm'),
('04-avance-accueil','Advanced mode: Home','Fixed side menu (Home, Live TV, Movies, Series, TV guide, Favourites, Search, Settings). Featured item and latest additions from the user\'s playlist.','Left: menu · Arrows: browse · OK: open'),
('05-avance-direct','Live TV','Groups, channel list with numbers, preview with now/next programme.','Up/Down: channel · Left/Right: column · OK: watch · Yellow: favourite · Blue/Guide: TV guide'),
('08-direct-4k','Full-screen live TV','Channel banner and real quality label of the stream (HD / Full HD / 4K / HDR). Upscaled content is never labelled native 4K.','Up/Down or CH+/-: zap · OK: channel list · Left: menu · Right/Info: banner · 0-9: number'),
('10-direct-liste','Channel list over video','Quick zapping list without leaving playback.','Up/Down: choose · OK: watch · Return: close'),
('14-guide-tv','TV guide','Two-hour grid when the source provides EPG data. Red line = current time.','Arrows: move · OK: watch · Return: back'),
('16-fiche-film','Movie details','Title, rating, description, Play and favourite.','Left/Right: buttons · OK: play · Yellow: favourite · Return: back'),
('17-lecture-film','Movie playback','Playback with on-screen progress bar and resume.','Play/Pause · FF/Right: +30 s · RW/Left: -10 s · Stop/Return: back · audio/subtitles from the on-screen controls'),
('19-fiche-serie','Series details','Seasons and episodes, resume position.','Left/Right: seasons/episodes · OK: play'),
('20-recherche','Search','On-screen keyboard and live results across all playlists.','Arrows: keys · OK: type · Right: results'),
('21-favoris','Favourites','Favourite channels, movies and series.','Arrows: browse · OK: open'),
('22-reglages','Settings','Mode, playlists, parental control, playback, phone setup, about.','Up/Down: category · Right: options · OK: change'),
('24-reglages-diag','Video diagnostic','Real stream and display resolution, bitrate, frame rate, dropped frames, cuts. Off by default during playback.','Up/Down: rows · OK: toggle overlay'),
('33-simplifie-direct','Simple mode','Large sections, channel list then playback, no extra panels.','Arrows · OK · Return'),
('36-recepteur-liste','Receiver mode','Starts on the last channel in full screen like a set-top box. Administrator actions are protected by a PIN.','Up/Down: channel · OK: list · Left: confirmation popup · Return: quit')]
for f,t,d,k in screens:
    s=p.slides.add_slide(blank); bg(s)
    txt(s,500000,250000,11200000,500000,t,24,True)
    s.shapes.add_picture(f'{S}/{f}.png',Emu(500000),Emu(900000),width=Emu(7400000))
    txt(s,8100000,900000,3700000,2600000,d,14,False,(201,212,224))
    txt(s,8100000,3600000,3700000,2600000,'Keys:\n'+k.replace(' · ','\n'),14,False,(69,195,255))
p.save(OUT)

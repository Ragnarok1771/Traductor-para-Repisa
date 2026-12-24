"""Dibuja los escenarios de compatibilidad, los lee con PaddleOCR y guarda imagen + lectura para
CompatibilityTest. Uso: python escenas.py CARPETA_DE_FUENTES (ver README.md). Todo es dibujo propio."""
import sys,json,pathlib,math,random,numpy as np,cv2
from PIL import Image,ImageDraw,ImageFont,ImageFilter
import lector
FD=pathlib.Path(sys.argv[1]); OUT=pathlib.Path(__file__).resolve().parents[2]/'app/src/test/resources/escenas'; OUT.mkdir(parents=True,exist_ok=True)
SANS='Nunito.ttf';JP='NotoSansJP.ttf';PIX='PressStart2P-Regular.ttf';ORN='Cinzel.ttf'
class E:
    """Un escenario: lo dibujado y la verdad (qué es cada cosa)."""
    def __init__(s,n,titulo,w=1920,h=1080,bg=(30,34,52),lang='en',reserva=False,zonas=()):
        s.n,s.titulo,s.lang,s.reserva,s.zonas=n,titulo,lang,reserva,list(zonas); s.im=Image.new('RGB',(w,h),bg); s.d=ImageDraw.Draw(s.im); s.textos=[];s.iconos=[];s.random=random.Random(n)
    def f(s,name,px,w=None):
        f=ImageFont.truetype(str(FD/name),px)
        if w:
            try:f.set_variation_by_axes([w])
            except OSError:pass
        return f
    def t(s,txt,x,y,px,es=None,rol='traducir',font=SANS,w=500,c=(245,245,245),a='la',borde=0,anota=True,cb=(0,0,0)):
        f=s.f(font,px,w); s.d.text((x,y),txt,font=f,fill=c,anchor=a,stroke_width=borde,stroke_fill=cb); b=s.d.textbbox((x,y),txt,font=f,anchor=a)
        if anota: s.textos.append(dict(t=txt,es=es,rol=rol,b=[int(v) for v in b]))
        return b
    def p(s,b,c,r=0,o=None,w=0): s.d.rounded_rectangle(b,r,fill=c,outline=o,width=w)
    def ico(s,b,kind='espadas',c=(40,36,34),bg=(236,226,196)):
        x0,y0,x1,y1=b; g=(x1-x0)//5
        if bg: s.d.rectangle(b,fill=bg)
        if kind=='espadas': s.d.line((x0+g,y0+g,x1-g,y1-g),fill=c,width=max(2,g//2+1)); s.d.line((x1-g,y0+g,x0+g,y1-g),fill=c,width=max(2,g//2+1))
        if kind=='escudo': s.d.polygon([(x0+g,y0+g),(x1-g,y0+g),(x1-g,(y0+y1)//2),((x0+x1)//2,y1-g),(x0+g,(y0+y1)//2)],fill=c)
        if kind=='circulo': s.d.ellipse((x0+2,y0+2,x1-2,y1-2),outline=c,width=max(2,g//2))
        if kind=='bota': s.d.line((x0+2*g,y0+g,x0+2*g,y1-g,x1-g,y1-g),fill=c,width=g)
        s.iconos.append(dict(b=list(b),k=kind))
    def fondo(s,kind):
        w,h=s.im.size; r=np.random.default_rng(s.n); y,x=np.mgrid[0:h,0:w]
        if kind=='madera': a=np.stack([88+18*np.sin(y/9+3*np.sin(x/170))+r.normal(0,4,(h,w)),58+12*np.sin(y/9+3*np.sin(x/170)),38+8*np.sin(y/9)],-1)
        if kind=='paisaje':
            n=cv2.resize(r.uniform(0,255,(h//60,w//60,3)),(w,h),interpolation=cv2.INTER_CUBIC); a=n*.45+np.stack([40+60*y/h,80+50*(1-y/h),120*(1-y/h)+20],-1)
        if kind=='degradado': a=np.stack([20+100*x/w,30+30*y/h,90-40*x/w],-1)
        s.im=Image.fromarray(np.uint8(np.clip(a,0,255))); s.d=ImageDraw.Draw(s.im)
    def inclinado(s,txt,cx,cy,px,ang,es,font=SANS,c=(255,240,200)):
        f=s.f(font,px,700); L=Image.new('RGBA',s.im.size,(0,0,0,0)); d=ImageDraw.Draw(L); d.text((cx,cy),txt,font=f,fill=c+(255,),anchor='mm'); L=L.rotate(-ang,center=(cx,cy),resample=Image.BICUBIC)
        s.im.paste(L,(0,0),L); s.d=ImageDraw.Draw(s.im); s.textos.append(dict(t=txt,es=es,rol='traducir',b=list(L.getbbox())))
    def fin(s):
        f=OUT/f'{s.n:02d}.jpg'; s.im.save(f,quality=88); L=lector.lee(cv2.cvtColor(cv2.imread(str(f)),cv2.COLOR_BGR2RGB))
        json.dump(dict(n=s.n,titulo=s.titulo,idioma=s.lang,reserva=s.reserva,zonas=s.zonas,textos=s.textos,iconos=s.iconos,lectura=L),open(OUT/f'{s.n:02d}.json','w'),ensure_ascii=False,separators=(',',':'))
        print(s.n,s.titulo,s.im.size,[d['t'] for d in L][:40],flush=True)
def ficha(e,x,y,nombre,mal,hp,k=1.0,icono=True,font=SANS):
    q=lambda v:int(v*k); w=q(190)
    e.p((x,y,x+w,y+q(64)),(244,240,232),q(10),(120,100,70),2); e.d.ellipse((x-q(24),y-q(58),x+q(36),y+q(2)),fill=(238,234,226),outline=(120,96,60),width=q(4))
    e.t('Lv',x+q(6),y-q(44),q(15),rol='cifra',c=(60,54,50),a='mm',font=font); e.t('13',x+q(6),y-q(24),q(24),rol='cifra',c=(60,54,50),a='mm',font=font)
    if icono: e.ico((x+q(48),y-q(40),x+q(80),y-q(8)))
    e.t(nombre,x+w//2,y+q(19),q(22),mal,'nombre',c=(60,54,50),a='mm',font=font); e.d.line((x+q(14),y+q(34),x+w-q(14),y+q(34)),fill=(170,150,120),width=2); e.t(f'HP  {hp} / {hp}',x+w//2,y+q(48),q(19),f'PS {hp}/{hp}','cifra',c=(60,54,50),a='mm',font=font)
def boton(e,x,y,ls,es,px=24,k='circulo',font=ORN):
    e.d.ellipse((x-52,y-132,x+52,y-28),fill=(44,40,38),outline=(214,168,70),width=7); e.iconos.append(dict(b=[x-52,y-132,x+52,y-28],k=k)); h=34*len(ls)+8; e.p((x-88,y-h//2,x+88,y+h//2),(240,232,212),4,(196,150,60),5)
    for i in(-1,1): e.d.ellipse((x+i*98-12,y-12,x+i*98+12,y+12),outline=(196,150,60),width=5); e.iconos.append(dict(b=[x+i*98-12,y-12,x+i*98+12,y+12],k='adorno'))
    f=e.f(font,px,700); bs=[]
    for i,l in enumerate(ls): yy=y+int((i-(len(ls)-1)/2)*30); e.d.text((x,yy),l,font=f,fill=(70,56,44),anchor='mm'); bs.append(e.d.textbbox((x,yy),l,font=f,anchor='mm'))
    e.textos.append(dict(t=' '.join(ls),es=es,rol='traducir',b=[int(min(b[0] for b in bs)),int(min(b[1] for b in bs)),int(max(b[2] for b in bs)),int(max(b[3] for b in bs))]))
def s1():
    e=E(1,'Menú de RPG con fichas de personajes'); e.fondo('madera'); 
    for (x,y,l,s) in((230,230,['Container'],'Contenedor'),(230,450,['Quest'],'Misión'),(230,680,['Gathering','Tools'],'Reuniendo herramientas'),(230,900,['Status'],'Estado')): boton(e,x,y,l,s)
    for i in range(5): x,y=420+e.random.randint(0,60),180+i*150; e.d.line((x,y,x,y-30,x+22,y-36,x+22,y-6),fill=(150,120,90),width=3); e.d.ellipse((x-9,y-6,x+3,y+5),outline=(150,120,90),width=3); e.iconos.append(dict(b=[x-10,y-38,x+26,y+8],k='tiza'))
    for x,n,m,h in((760,'Lent','Cuaresma',97),(1120,'Ryza','Ryza',72),(1480,'Tao','Tao',51)): ficha(e,x,760,n,m,h)
    e.t('Select',1180,1010,30,'Seleccionar');e.t('B',1320,1010,30,rol='control');e.t('Back',1350,1010,30,'Volver');e.t('A',1450,1010,30,rol='control');e.t('Confirm',1482,1010,30,'Confirmar'); return e
def s2():
    e=E(2,'Menú retro con letra pixelada',1440,1080,(0,0,0)); e.p((40,40,700,760),(8,16,96),0,(240,240,240),8)
    for i,(t,s) in enumerate((('ITEM','ARTÍCULO'),('MAGIC','MAGIA'),('EQUIP','EQUIP'),('STATUS','ESTADO'),('SAVE','AHORRAR'))): e.t(t,130,110+i*120,40,s,font=PIX,w=None)
    e.d.polygon([(70,110),(105,130),(70,150)],fill=(255,255,255)); e.iconos.append(dict(b=[70,110,105,150],k='cursor')); e.p((760,40,1400,300),(8,16,96),0,(240,240,240),8); e.t('GOLD 1250',800,110,40,'ORO 1250',font=PIX,w=None); e.t('LV 12',800,200,40,rol='cifra',font=PIX,w=None); return e
def dialogo(e,x0,y0,x1,y1,ls,es,px=44,font=SANS,c=(50,40,34),bg=(246,240,226),top=60,izq=70):
    e.p((x0,y0,x1,y1),bg,24,(120,96,70),5); f=e.f(font,px,500); bs=[]
    for i,l in enumerate(ls): p=(x0+izq,y0+top+i*int(px*1.45)); e.d.text(p,l,font=f,fill=c); bs.append(e.d.textbbox(p,l,font=f))
    e.textos.append(dict(t=(' ' if e.lang=='en' else '').join(ls),es=es,rol='traducir',b=[int(min(b[0] for b in bs)),int(min(b[1] for b in bs)),int(max(b[2] for b in bs)),int(max(b[3] for b in bs))]))
def s3():
    e=E(3,'Conversación japonesa horizontal',lang='ja'); e.fondo('paisaje'); e.p((230,690,520,760),(120,60,60),12); e.t('ライザ',375,725,40,'Raiza','nombre',font=JP,a='mm'); dialogo(e,200,770,1720,1040,['この扉には鍵がかかっている。','ほかの道を探したほうがよさそうだ。'],'Esta puerta está cerrada con llave. Será mejor buscar otro camino.',font=JP); return e
def s4():
    e=E(4,'Conversación japonesa vertical',lang='ja'); e.fondo('degradado'); e.p((1380,120,1660,900),(250,246,236),20,(90,70,50),4); f=e.f(JP,46,500)
    for i,l in enumerate(('この先は危険だから','近づかないほうがいい')):
        for j,ch in enumerate(l): e.d.text((1580-i*90,180+j*56),ch,font=f,fill=(40,34,30),anchor='mm')
    e.textos.append(dict(t='この先は危険だから近づかないほうがいい',es='Más adelante es peligroso, mejor no te acerques.',rol='traducir',b=[1466,156,1604,756])); return e
def s5():
    e=E(5,'Novela visual con retrato y nombre'); e.fondo('paisaje'); e.d.ellipse((760,180,1160,680),fill=(226,184,160)); e.iconos.append(dict(b=[760,180,1160,680],k='retrato')); e.t('Rose',330,790,42,'Rosa','nombre',c=(255,220,160),borde=2)
    dialogo(e,200,850,1720,1050,['I knew you would come back to this place,','even after everything that happened, Rose.'],'Sabía que volverías a este lugar, incluso después de todo lo que pasó, Rosa.',px=42,top=40,c=(240,240,250),bg=(24,26,40)); return e
def s6():
    e=E(6,'Subtítulos sobre fondo con dibujo'); e.fondo('paisaje'); f=e.f(SANS,46,700)
    for i,l in enumerate(('Would you kindly find a crowbar','or something similar?')): e.d.text((960,900+i*62),l,font=f,fill=(255,255,255),anchor='mm',stroke_width=3,stroke_fill=(0,0,0))
    e.textos.append(dict(t='Would you kindly find a crowbar or something similar?',es='¿Serías tan amable de buscar una palanca o algo parecido?',rol='traducir',b=[600,876,1320,990])); e.t('AMMO 24',1660,60,34,'MUNICIÓN 24',borde=2); return e
def s7():
    e=E(7,'Inventario con varias columnas',bg=(36,30,28)); N=[('Healing Herb','Hierba curativa',12),('Iron Sword','Espada de hierro',1),('Fire Bomb','Bomba de fuego',7),('Antidote','Antídoto',3),('Travel Cloak','Capa de viaje',1),('Old Map','Mapa antiguo',2),('Silver Ring','Anillo de plata',1),('Spirit Water','Agua espiritual',9)]
    for i,(t,s,q) in enumerate(N*2):
        if i>=14: break
        x,y=120+(i%2)*880,130+(i//2)*120; e.p((x,y,x+800,y+90),(58,48,42),8); e.ico((x+14,y+15,x+74,y+75),('escudo','bota','circulo','espadas')[i%4],(220,190,120),(80,66,56)); e.t(t,x+100,y+45,34,s,a='lm'); e.t(f'x{q}',x+770,y+45,34,rol='cifra',a='rm')
    return e
def s8():
    e=E(8,'Tabla de estadísticas',bg=(18,28,40))
    for i,(t,s,v,m) in enumerate((('Strength','Fuerza',34,'+2'),('Defense','Defensa',28,'+5'),('Speed','Velocidad',41,'-1'),('Luck','Suerte',12,'+0'),('Magic','Magia',57,'+9'),('Resistance','Resistencia',19,'+3'))): y=200+i*110; e.t(t,300,y,42,s); e.t(str(v),1000,y,42,rol='cifra',a='ra'); e.t(m,1180,y,42,rol='cifra',a='ra',c=(120,230,140)); e.d.line((280,y+76,1220,y+76),fill=(60,80,100),width=2)
    e.t('HP',300,90,42,'PS','cifra'); e.t('120/120',420,90,42,rol='cifra'); e.t('60 FPS',1700,30,28,rol='cifra',c=(255,60,90)); return e
def s9():
    e=E(9,'Menú ornamental'); e.fondo('degradado')
    for i,(l,s) in enumerate(((['Atelier'],'Atelier'),(['Recipe','Book'],'Libro de recetas'),(['World','Map'],'Mapa del mundo'),(['Save','Data'],'Datos guardados'),(['Return to','Title'],'Volver al título'))): boton(e,300+i*330,560,l,s,px=26)
    return e
def s10():
    e=E(10,'Letra estilizada',bg=(70,14,24)); e.d.polygon([(0,300),(1920,120),(1920,760),(0,980)],fill=(20,18,22))
    for i,(t,s) in enumerate((('Take Your Time','Tómate tu tiempo'),('Skill','Habilidad'),('Persona','Persona'),('Confidant','Confidente'),('System','Sistema'))): e.t(t,320+i*50,280+i*120,70,s,font='Exo2-Italic.ttf',w=900,c=(250,250,250))
    return e
def s11():
    e=E(11,'Indicadores circulares de nivel',bg=(24,44,40))
    for i,(n,m,l) in enumerate((('Marth','Marth',7),('Caeda','Caeda',5),('Hope','Esperanza',11),('Draug','Draug',9))): x=300+i*400; e.d.ellipse((x-90,300,x+90,480),outline=(230,200,90),width=10,fill=(40,60,56)); e.t('LV',x,350,28,rol='cifra',a='mm'); e.t(str(l),x,410,64,rol='cifra',a='mm'); e.t(n,x,540,38,m,'nombre',a='mm'); e.t(f'HP {20+i}/{20+i}',x,592,30,f'PS {20+i}/{20+i}','cifra',a='mm')
    return e
def s12():
    e=E(12,'Iconos junto a palabras',bg=(44,40,60))
    for i,(k,t,s) in enumerate((('espadas','Attacker','Atacante'),('escudo','Defender','Defensor'),('bota','Supporter','Seguidor'),('circulo','Options','Opciones'))): y=220+i*150; e.p((400,y,1100,y+100),(70,62,92),10); e.ico((420,y+22,476,y+78),k,(250,230,170),None); e.t(t,500,y+50,44,s,a='lm')
    e.t('X-Ray Vision',1250,270,44,'Visión de rayos X'); e.t('Plan B',1250,420,44,'Plan B'); return e
def s13():
    e=E(13,'Pantalla con idiomas mezclados',lang='ja',bg=(26,26,34))
    for i,(t,s) in enumerate((('NEW GAME','NUEVA PARTIDA'),('つづきから','Continuar'),('設定','Ajustes'),('ギャラリー','Galería'))): e.t(t,960,300+i*140,56,s,font=JP,a='mm')
    e.t('Press Aボタン',960,940,36,'Pulsa el botón A',font=JP,a='mm'); return e
def s14():
    e=E(14,'Texto progresivo a medio escribir'); dialogo(e,160,760,1760,1040,['The elder told me that the old mine has been','closed since the acc'],'El anciano me dijo que la vieja mina está cerrada desde el acc'); return e
def s15():
    e=E(15,'Opciones de diálogo'); e.fondo('paisaje')
    for i,(t,s) in enumerate((('Yes, I will help you.','Sí, te ayudaré.'),('I need some time to think.','Necesito tiempo para pensarlo.'),('No.','No.'))): y=380+i*110; e.p((560,y,1360,y+86),(20,22,34),40,(200,180,120),3); e.t(t,960,y+43,38,s,a='mm')
    return e
def s16():
    e=E(16,'Interfaz con textos pequeños',bg=(20,22,26))
    for i,(t,s) in enumerate((('Quick save','Guardado rápido'),('Weapon wheel','Rueda de armas'),('Toggle crouch','Agacharse'),('Open journal','Abrir el diario'),('Drop item','Soltar objeto'),('Cast spell','Lanzar hechizo'))): e.t(t,60+(i%3)*300,940+(i//3)*46,20,s); e.t('QERCJF'[i],24+(i%3)*300,940+(i//3)*46,20,rol='control',c=(255,210,90))
    return e
def s17():
    e=E(17,'Elementos inclinados',bg=(90,20,30)); e.inclinado('All-Out Attack',620,400,90,-12,'Ataque total'); e.inclinado('Critical Hit',1300,700,70,9,'Golpe crítico'); return e
def s18():
    e=E(18,'Carteles del escenario'); e.fondo('paisaje'); e.p((300,300,900,470),(120,84,50),6,(70,46,24),8); e.t('Riverside Inn',600,385,62,'Posada de la ribera',a='mm',font='MedievalSharp.ttf',c=(240,226,190)); e.p((1250,420,1640,560),(210,210,200),4,(60,60,60),6); e.t('NO ENTRY',1445,490,54,'PROHIBIDO EL PASO',a='mm',font='Oswald.ttf',c=(170,30,30)); return e
def s19():
    e=E(19,'Pantalla con zonas excluidas',zonas=[[1560,40,1880,320]]); e.p((1560,40,1880,320),(60,90,60)); e.t('North Gate',1720,180,34,None,'excluido',a='mm'); e.t('60 FPS',40,30,28,rol='cifra',c=(255,60,90)); dialogo(e,200,780,1720,1020,['The gate will open at dawn.'],'La puerta se abrirá al amanecer.'); return e
def s20():
    e=E(20,'Otra resolución y formato',1280,960,(0,0,0)); e.p((160,0,1120,960),(40,60,110)); e.p((200,640,1080,900),(10,14,40),16,(230,230,240),4); f=e.f('VT323-Regular.ttf',52)
    for i,l in enumerate(('Prof. Oak: There is a time','and place for everything!')): e.d.text((240,680+i*64),l,font=f,fill=(255,255,255))
    e.textos.append(dict(t='Prof. Oak: There is a time and place for everything!',es='Prof. Oak: ¡Hay un momento y un lugar para todo!',rol='traducir',b=[240,690,790,796])); return e
# ── Reserva: se dibujan una vez y no se usan para ajustar nada ──
def r21():
    e=E(21,'Reserva: grupo de combate',1600,900,(52,28,60),reserva=True)
    for x,n,m,h in((180,'Maya','Maya',210),(560,'Grace','Gracia',188),(940,'Dawn','Amanecer',340)): ficha(e,x,640,n,m,h,1.35,font='Oswald.ttf')
    e.t('Auto Battle',1330,120,40,'Batalla automática',font='Oswald.ttf'); e.t('Escape',1330,190,40,'Escapar',font='Oswald.ttf'); return e
def r22():
    e=E(22,'Reserva: tienda',2560,1440,(238,228,206),reserva=True); K=dict(c=(60,44,30))
    for i,(t,s,p) in enumerate((('Steel Lance','Lanza de acero','1,200'),('Healing Staff','Bastón curativo','850'),('Vulnerary','Vulnerario','300'),('Door Key','Llave de puerta','50'))): y=300+i*170; e.p((300,y,1900,y+130),(226,206,170),12,(150,110,60),4); e.ico((330,y+25,410,y+105),('espadas','circulo','escudo','bota')[i],(120,80,30),(240,226,196)); e.t(t,460,y+65,56,s,a='lm',**K); e.t(p,1840,y+65,56,rol='cifra',a='rm',**K)
    e.t('Shop',1100,170,80,'Tienda',a='mm',font=ORN,**K); return e
def r23():
    e=E(23,'Reserva: aventura con acertijos',1024,768,(224,210,180),lang='ja',reserva=True); e.p((60,520,964,740),(252,248,238),20,(130,90,50),5); e.t('ルーク',150,480,34,'Ruku','nombre',font='ShipporiMincho-Regular.ttf',w=None,c=(90,50,20)); dialogo(e,60,520,964,740,['先生、この手紙を見てください！','村の地図が入っていました。'],'¡Profesor, mire esta carta! Traía un mapa del pueblo.',px=36,font='ShipporiMincho-Regular.ttf'); e.t('ヒントメダル 12',800,60,28,'Medallas de pista 12',font=JP,a='mm',c=(90,50,20)); return e
def r24():
    e=E(24,'Reserva: juego en primera persona',3840,2160,reserva=True); e.fondo('paisaje'); e.t('Whiterun Guard',1920,1500,64,'Guardia de Carrera Blanca',a='mm',borde=3); e.t('E',1780,1610,60,rol='control',borde=3); e.t('Talk',1850,1610,60,'Hablar',borde=3); e.t('Discovered: Bleak Falls Barrow',1920,300,84,'Descubierto: Túmulo de las Cataratas Lúgubres',a='mm',font=ORN,borde=3); return e
def r25():
    e=E(25,'Reserva: portátil antigua ampliada',1600,1440,(200,216,160),reserva=True); K=dict(font=PIX,w=None,c=(30,44,30)); e.p((40,960,1560,1400),(224,236,190),0,(30,44,30),10); f=e.f(PIX,50)
    for i,l in enumerate(('A wild creature','appeared!')): e.d.text((110,1050+i*140),l,font=f,fill=(30,44,30))
    e.textos.append(dict(t='A wild creature appeared!',es='¡Apareció una criatura salvaje!',rol='traducir',b=[110,1050,860,1240])); e.t('SPARKY',110,120,50,'CHISPA','nombre',**K); e.t('L5',620,120,50,rol='cifra',**K); e.t('HP 20/20',110,220,50,'PS 20/20','cifra',**K); return e
def r26():
    e=E(26,'Reserva: controles al pie',bg=(12,12,16),reserva=True); x=300
    for k,t,s in(('L1','Previous','Anterior'),('R1','Next','Siguiente'),('X','Details','Detalles'),('Y','Sort','Ordenar'),('B','Close','Cerrar')): e.p((x,990,x+60,1040),(230,230,236),10); e.t(k,x+30,1015,32,rol='control',c=(20,20,26),a='mm'); b=e.t(t,x+76,1015,34,s,a='lm'); x=int(b[2])+50
    e.t('Journal',960,120,60,'Diario',a='mm',font=ORN); return e
# ── Segunda reserva: escritas con el código ya terminado, para medir lo que no se ha visto ──
def r27():
    e=E(27,'Reserva: diario de misiones',1920,1080,(28,34,30),reserva=True); K=dict(font='Oswald.ttf',w=400)
    for i,(t,s,sel) in enumerate((('The Lost Heir','El heredero perdido',1),('A Bitter Harvest','Una cosecha amarga',0),('Rats in the Cellar','Ratas en el sótano',0),('Old Debts','Viejas deudas',0))): y=220+i*96; e.p((100,y,760,y+80),(70,84,60) if sel else (40,48,42),6); e.t(t,140,y+40,38,s,a='lm',**K)
    e.t('Quests',140,110,56,'Misiones',font='Oswald.ttf',w=700); e.t('3/12',700,130,34,rol='cifra',a='ra',**K)
    f=e.f('Oswald.ttf',34,300); L=['Lady Merrin believes that her brother is still alive.','Search the ruins north of the river and bring back','any proof you can find before the festival begins.']
    for i,l in enumerate(L): e.d.text((860,260+i*52),l,font=f,fill=(220,224,210))
    e.textos.append(dict(t=' '.join(L),es='Lady Merrin cree que su hermano sigue vivo. Registra las ruinas al norte del río y trae cualquier prueba que encuentres antes de que empiece el festival.',rol='traducir',b=[860,266,1600,404])); e.t('Reward: 450 gold',860,520,34,'Recompensa: 450 de oro',**K); return e
def r28():
    e=E(28,'Reserva: ajustes con valores a la derecha',1280,720,(240,242,246),reserva=True); K=dict(c=(40,44,54))
    for i,(t,s,v,vs) in enumerate((('Difficulty','Dificultad','Normal','Normal'),('Text speed','Velocidad del texto','Fast','Rápida'),('Subtitles','Subtítulos','On','Activado'),('Music volume','Volumen de la música','80%',None),('Camera shake','Temblor de cámara','Off','Desactivado'))): y=130+i*90; e.t(t,200,y,30,s,**K); e.t(v,1080,y,30,vs,rol='traducir' if vs else 'cifra',a='ra',**K); e.d.line((190,y+58,1090,y+58),fill=(200,204,212),width=2)
    e.t('Options',640,60,40,'Opciones',a='mm',**K); return e
def r29():
    e=E(29,'Reserva: menú japonés de combate',1920,1080,lang='ja',reserva=True); e.fondo('degradado'); e.p((120,620,620,1020),(14,16,40),18,(210,210,240),5)
    for i,(t,s) in enumerate((('たたかう','Luchar'),('まほう','Magia'),('どうぐ','Objetos'),('にげる','Huir'))): e.t(t,220,660+i*88,50,s,font='DotGothic16-Regular.ttf',w=None)
    e.p((680,620,1800,1020),(14,16,40),18,(210,210,240),5); e.t('HP 128/140',760,690,44,'PS 128/140','cifra',font=JP); e.t('MP 36/52',760,790,44,'PM 36/52','cifra',font=JP); e.t('スライムがあらわれた！',960,200,56,'¡Apareció un limo!',font='DotGothic16-Regular.ttf',w=None,a='mm'); return e
def r30():
    e=E(30,'Reserva: mapa con lugares y aviso',1920,1080,(196,180,140),reserva=True); K=dict(font='MedievalSharp.ttf',w=None,c=(60,40,20))
    for t,s,x,y in(('Whispering Woods','Bosque Susurrante',420,300),('Harbor','Puerto',1400,260),('Abandoned Mill','Molino abandonado',900,560),('Castle','Castillo',1500,700)): e.d.ellipse((x-14,y-60,x+14,y-32),fill=(160,40,30)); e.iconos.append(dict(b=[x-14,y-60,x+14,y-32],k='marca')); e.t(t,x,y,44,s,a='mm',**K)
    e.p((620,930,1300,1010),(40,28,16),10); e.t('You are being followed.',960,970,40,'Alguien te está siguiendo.',a='mm',font='MedievalSharp.ttf',w=None,c=(240,224,190)); return e
def r31():
    e=E(31,'Reserva: ficha de estado de un personaje',1920,1080,(44,30,54),reserva=True); e.p((140,140,820,940),(244,238,246),24); K=dict(c=(56,40,66))
    e.t('Seraphine',480,210,60,'Serafina','nombre',a='mm',**K); e.t('HP 64/64',480,290,38,'PS 64/64','cifra',a='mm',**K)
    for i,(t,s,v) in enumerate((('Attack','Ataque',18),('Dexterity','Destreza',22),('Charm','Encanto',31),('Resistance','Resistencia',14))): y=400+i*100; e.t(t,220,y,40,s,**K); e.t(str(v),740,y,40,rol='cifra',a='ra',**K)
    e.t('Equipped Weapon',920,200,44,'Arma equipada'); e.t('Moonlit Dagger',980,280,38,'Daga lunar'); e.t('Sharp enough to cut through starlight.',980,340,30,'Tan afilada que corta la luz de las estrellas.'); return e
def r32():
    e=E(32,'Reserva: novela visual japonesa con opciones',1280,720,lang='ja',reserva=True); e.fondo('paisaje')
    for i,(t,s) in enumerate((('手伝う','Ayudar'),('断る','Rechazar'))): e.p((400,200+i*100,880,270+i*100),(250,240,250),30,(200,120,170),3); e.t(t,640,235+i*100,34,s,font=JP,a='mm',c=(90,40,70))
    e.p((60,500,1220,700),(250,246,252),20,(200,120,170),4); f=e.f('ShipporiMincho-Regular.ttf',32); L=['「もしよかったら、いっしょに図書館へ行きませんか。','　静かで落ち着く場所なんです」']
    for i,l in enumerate(L): e.d.text((110,540+i*56),l,font=f,fill=(70,40,60))
    e.textos.append(dict(t=''.join(L).replace('　',''),es='«Si te apetece, ¿vamos juntos a la biblioteca? Es un sitio tranquilo.»',rol='traducir',b=[116,546,870,628])); return e
# ── 0.4.5: menús secundarios ──
def valor(e,t,s,x,y,px=30,**k):
    """Un valor entre flechas, centrado en su sitio."""
    e.t(t,x,y,px,s,a='mm',rol='traducir' if s else 'cifra',**k)
    for d in(-1,1): e.d.polygon([(x+d*150,y),(x+d*132,y-11),(x+d*132,y+11)],fill=(214,180,96)); e.iconos.append(dict(b=[x+d*150-(0 if d<0 else 18),y-11,x+d*150+(18 if d<0 else 0),y+11],k='flecha'))
def deslizador(e,x0,x1,y,v,c=(214,180,96)):
    e.p((x0,y-5,x1,y+5),(90,92,104),5); m=int(x0+(x1-x0)*v); e.p((x0,y-5,m,y+5),c,5); e.d.ellipse((m-13,y-13,m+13,y+13),fill=(246,246,250)); e.iconos.append(dict(b=[m-13,y-13,m+13,y+13],k='deslizador'))
def interruptor(e,x,y,si):
    e.p((x,y-16,x+64,y+16),(96,190,120) if si else (90,92,104),16); k=x+48 if si else x+16; e.d.ellipse((k-12,y-12,k+12,y+12),fill=(250,250,250)); e.iconos.append(dict(b=[x,y-16,x+64,y+16],k='interruptor'))
def m33():
    e=E(33,'Ajustes con categorías, valores entre flechas y descripción',bg=(26,28,40)); e.t('Settings',90,60,54,'Ajustes',w=700)
    for i,(t,s,k) in enumerate((('Gameplay','Jugabilidad','espadas'),('Audio','Audio','circulo'),('Graphics','Gráficos','escudo'),('Controls','Controles','bota'))):
        y=210+i*96; sel=i==0; e.p((70,y-38,430,y+38),(232,222,190) if sel else (40,44,60),8); e.ico((88,y-24,136,y+24),k,(40,36,34) if sel else (214,180,96),None); e.t(t,156,y,34,s,a='lm',c=(40,36,34) if sel else (235,235,240))
    for i,(t,s,v,vs) in enumerate((('Difficulty','Dificultad','Normal','Normal'),('Battle speed','Velocidad de batalla','Fast','Rápida'),('Message window','Ventana de mensajes','Always show','Mostrar siempre'),('Camera reset','Restablecer la cámara','Automatic','Automática'),('Enemy level','Nivel enemigo','3',None))):
        y=210+i*92; sel=i==1; K=dict(c=(30,28,30)) if sel else {}; e.p((490,y-36,1830,y+36),(236,214,150) if sel else (36,40,54),6); e.t(t,530,y,32,s,a='lm',**K); valor(e,v,vs,1610,y,**K)
    e.p((490,880,1830,1010),(18,20,30),10,(90,92,104),2); e.t('Changes how quickly actions play out during combat.',530,945,30,'Cambia la rapidez con la que se ejecutan las acciones en combate.',a='lm'); return e
def m34():
    e=E(34,'Ajustes con deslizadores e interruptores',1280,720,(16,18,26)); e.t('Sound',640,56,40,'Sonido',a='mm',w=700)
    for i,(t,s,v) in enumerate((('Master volume','Volumen general',80),('Music','Música',55),('Sound effects','Efectos de sonido',100),('Voices','Voces',30))): y=150+i*72; e.t(t,120,y,27,s,a='lm'); deslizador(e,520,980,y,v/100); e.t(str(v),1090,y,27,rol='cifra',a='rm')
    for i,(t,s,si) in enumerate((('Subtitles','Subtítulos',1),('Mute in background','Silenciar en segundo plano',0),('Controller vibration','Vibración del mando',1))): y=450+i*72; e.t(t,120,y,27,s,a='lm'); interruptor(e,1026,y,si)
    return e
def m35():
    e=E(35,'Opciones con el valor pegado a la etiqueta',1280,960,(70,52,40)); e.p((80,120,1200,840),(238,226,200),14,(120,90,50),5); K=dict(c=(66,48,34)); e.t('Options',640,70,48,'Opciones',a='mm',font=ORN,w=700)
    for i,(t,s,v,vs) in enumerate((('Text speed','Velocidad del texto','Slow','Lenta'),('Window color','Color de ventana','Blue','Azul'),('Run by default','Correr siempre','Yes','Sí'),('Voice language','Idioma de las voces','Japanese','Japonés'),('Auto save','Guardado automático','Off','Desactivado'))): y=200+i*118; b=e.t(t,150,y,38,s,a='lm',**K); e.t(v,int(b[2])+64,y,38,vs,a='lm',c=(170,60,30)); e.d.line((140,y+50,1140,y+50),fill=(190,168,130),width=2)
    return e
def m36():
    e=E(36,'Ajustes en dos columnas con pestañas'); e.fondo('degradado')
    for k,x in(('L1',130),('R1',1790)): e.p((x-40,60,x+40,116),(230,230,236),12); e.t(k,x,88,32,rol='control',c=(20,20,26),a='mm')
    for i,(t,s) in enumerate((('System','Sistema'),('Display','Pantalla'),('Language','Idioma'),('Network','Red'))): x=390+i*380; e.t(t,x,88,38,s,a='mm',w=700 if i==1 else 500,c=(255,255,255) if i==1 else (170,170,190)); i==1 and e.d.rectangle((x-90,122,x+90,128),fill=(255,210,90))
    for j,(h,hs,F) in enumerate((('Picture','Imagen',(('Brightness','Brillo','50',None),('Contrast','Contraste','High','Alto'),('Resolution','Resolución','1920 x 1080',None),('Motion blur','Desenfoque de movimiento','Off','No'))),('Interface','Interfaz',(('Minimap','Minimapa','On','Sí'),('Damage numbers','Números de daño','On','Sí'),('Text size','Tamaño del texto','Large','Grande'),('Quest marker','Marcador de misión','Simple','Simple'))))):
        x=110+j*880; e.t(h,x+20,220,34,hs,a='lm',c=(255,210,90),w=700)
        for i,(t,s,v,vs) in enumerate(F): y=310+i*110; e.p((x,y-42,x+820,y+42),(24,24,44),10); e.t(t,x+24,y,32,s,a='lm'); e.t(v,x+790,y,32,vs,rol='traducir' if vs else 'cifra',a='rm',c=(200,220,255))
    return e
def m37():
    e=E(37,'Ajustes en japonés',lang='ja',bg=(236,238,244)); e.p((160,150,1760,960),(252,252,255),18,(150,160,190),4); e.t('環境設定',240,84,50,'Configuración',font=JP,a='lm',w=700,c=(40,50,80))
    for i,(t,s,v,vs) in enumerate((('文字の速さ','Velocidad del texto','はやい','Rápida'),('画面の明るさ','Brillo de pantalla','ふつう','Normal'),('自動セーブ','Autoguardado','あり','Sí'),('音声の言語','Idioma de voces','日本語','Japonés'),('振動機能','Vibración','なし','No'))): y=240+i*140; sel=i==2; e.p((190,y-52,1730,y+52),(70,96,170) if sel else (240,242,248),10); C=(255,255,255) if sel else (40,50,80); e.t(t,240,y,42,s,font=JP,a='lm',c=C); e.t(v,1670,y,42,vs,font=JP,a='rm',c=C)
    return e
def m38():
    e=E(38,'Menú de opciones con iconos entre los textos'); e.fondo('madera')
    for i,(k,t,s,v,vs) in enumerate((('espadas','Auto attack','Ataque automático','Enabled','Activado'),('escudo','Guard timing','Momento de defensa','Easy','Fácil'),('bota','Dash type','Tipo de carrera','Hold','Mantener'),('circulo','Lock target','Fijar objetivo','Nearest','Más cercano'))):
        y=230+i*170; e.p((260,y-60,1660,y+60),(244,236,214) if i!=2 else (255,206,96),16,(110,80,40),4); C=dict(c=(56,42,32),w=700); e.ico((290,y-36,362,y+36),k,(150,84,40),None); e.t(t,390,y,42,s,a='lm',**C); e.ico((980,y-26,1032,y+26),'circulo',(150,84,40),None); e.t(v,1620,y,42,vs,a='rm',**C)
    e.t('A',1240,980,34,rol='control',borde=2); e.t('Accept',1290,980,34,'Aceptar',borde=2); e.t('B',1460,980,34,rol='control',borde=2); e.t('Cancel',1510,980,34,'Cancelar',borde=2); return e
def barra(n,titulo,px,gap,ic,L,arriba,font=SANS,lang='en',bajo=False):
    e=E(n,titulo,lang=lang); e.fondo('paisaje'); x=1900
    for t,es,k in reversed(L):
        b=e.t(t,x,1044,px,es.strip('*'),font=font,rol='panel' if '*' in es else 'traducir',a='rm',borde=2,w=600); x=b[0]-gap; e.ico((x-ic,1044-ic//2,x,1044+ic//2),k,(30,30,36),(236,236,240)); x-=ic+gap
    e.t(arriba[0],60,60,40,arriba[1],font=font,borde=2); return e
def m39(): return barra(39,'Barra de botones apretada',26,6,34,(('Menu','Menú','circulo'),('Memo','Nota','escudo'),('Photo Mode','Modo foto','circulo'),('Run On','Correr','bota'),('Gathering Tools','Herramientas de recolección','espadas'),('Event Log','Registro de eventos','escudo')),('Ember Island','Isla de las Brasas'))
def m40(): return barra(40,'Barra de botones en japonés',28,8,34,(('メニュー','Menú','circulo'),('写真モード','Modo foto','escudo'),('採集道具','Herramientas de recolección*','espadas'),('記録','Registro*','bota'),('戻る','Volver*','circulo')),('港の市場','Puerto'),JP,'ja')
def m41(): return barra(41,'Barra de botones en minúsculas y muy apretada',22,3,26,(('map','Mapa*','circulo'),('change weapon set','Cambiar de armas','espadas'),('sort items','Ordenar objetos','escudo'),('close','Cerrar*','circulo')),('Harbor Storage','Almacén del puerto'))
for k in [int(a) for a in sys.argv[2:]] or range(1,42): (globals().get(f'm{k}') or globals().get(f's{k}') or globals()[f'r{k}'])().fin()

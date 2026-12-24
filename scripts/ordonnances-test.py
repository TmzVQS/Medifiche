# Ordonnances inventées : propres, scannées, photographiées (biais, perspective, ombre, flou, bruit)
import random,math,json,os,sys
from PIL import Image,ImageDraw,ImageFont,ImageFilter
import numpy as np
out=sys.argv[1]; R=random.Random(5); F='/System/Library/Fonts/Supplemental/'
fonts=[('Arial.ttf','Arial Bold.ttf'),('Times New Roman.ttf','Times New Roman Bold.ttf'),('Courier New.ttf','Courier New Bold.ttf'),('Verdana.ttf','Verdana Bold.ttf')]
rx=[
 [("DOLIPRANE 1000 mg, comprimé","1 comprimé 3 fois par jour si douleur, sans dépasser 3 comprimés par jour"),("AMOXICILLINE 500 mg, gélule","1 gélule matin, midi et soir pendant 7 jours"),("KARDEGIC 75 mg, poudre pour solution buvable en sachet","1 sachet le midi. QSP 3 mois")],
 [("LEVOTHYROX 75 microgrammes, comprimé sécable","1 comprimé le matin à jeun"),("BISOPROLOL 2,5 mg cp","1/2 cp matin et soir"),("ELIQUIS 5 mg cp","1 cp matin et soir"),("PREDNISOLONE 20 mg cp effervescent","3 cp le matin pendant 3 jours puis 2 cp pendant 2 jours")],
 [("METFORMINE 1000 mg, comprimé","1 cp matin, midi et soir pendant les repas"),("RAMIPRIL 5 mg, gélule","1 gélule le soir"),("NOVATREX 2,5 mg, comprimé","4 comprimés une fois par semaine le lundi"),("SPASFON LYOC 80 mg","2 lyophilisats si douleur, maximum 6 par jour")],
 [("OMEPRAZOLE 20 mg gélule","1-0-0"),("TAHOR 10 mg, comprimé pelliculé","0-0-1"),("PREVISCAN 20 mg","3/4 cp le soir"),("TRAMADOL 50 mg gélule","1 gélule toutes les 6 heures si besoin")],
]
def page(i,items=None,ft=None):
    a,b=ft or fonts[i%4]; W,H=2480,3508; im=Image.new('RGB',(W,H),'white'); d=ImageDraw.Draw(im)
    f=lambda s,bold=False: ImageFont.truetype(F+(b if bold else a),s)
    d.text((200,180),"Docteur Claire MARTIN",font=f(64,1),fill='black'); d.text((200,270),"Médecine générale",font=f(46),fill='black'); d.text((200,330),"12 rue des Lilas - 44000 NANTES",font=f(42),fill='black')
    d.text((200,390),"Tél : 02 40 00 00 00   RPPS 10001234567",font=f(42),fill='black'); d.text((1500,560),"Nantes, le 20/12/2026",font=f(46),fill='black')
    d.text((200,680),"Mme Jeanne DUPONT",font=f(54,1),fill='black'); d.text((200,755),"Née le 14/05/1958",font=f(46),fill='black')
    y=950
    for n,(h,p) in enumerate(items or rx[i],1):
        d.text((200,y),f"{n}) {h}",font=f(50,1),fill='black'); y+=80
        d.text((280,y),p,font=f(46),fill='black'); y+=170
    d.text((200,y+60),"A renouveler 2 fois",font=f(46),fill='black'); d.text((1600,y+220),"Signature",font=f(42),fill='black')
    return im
def photo(im,k,size=3000,soft=1.0,dark=1.0):
    r=random.Random(k); W,H=im.size; bg=Image.new('RGB',(W+500,H+500),(96,72,54)); bg.paste(im,(250,250)); W2,H2=bg.size
    m=[r.uniform(-1,1)*W2*0.03 for _ in range(8)]
    src=[(0,0),(W2,0),(W2,H2),(0,H2)]; dst=[(x+m[2*i],y+m[2*i+1]) for i,(x,y) in enumerate(src)]
    A=[];B=[]
    for (x,y),(u,v) in zip(src,dst): A+=[[x,y,1,0,0,0,-u*x,-u*y],[0,0,0,x,y,1,-v*x,-v*y]]; B+=[u,v]
    c=np.linalg.solve(np.array(A),np.array(B)); bg=bg.transform(bg.size,Image.PERSPECTIVE,c,Image.BICUBIC,fillcolor=(96,72,54)).rotate(r.uniform(-1.8,1.8),Image.BICUBIC,fillcolor=(96,72,54))
    bg=bg.resize((size,int(size*H2/W2))).filter(ImageFilter.GaussianBlur(r.uniform(0.8,1.8)*soft))
    x=np.asarray(bg).astype(float); h,w,_=x.shape; g=np.linspace(1,r.uniform(.5,.75)*dark,w)[None,:,None]*np.linspace(r.uniform(.8,1),1,h)[:,None,None]
    x=x*g+np.random.default_rng(k).normal(0,7,x.shape); return Image.fromarray(x.clip(0,255).astype('uint8'))
drugs=["DOLIPRANE 1000 mg, comprimé","KARDEGIC 75 mg, poudre pour solution buvable en sachet","LEVOTHYROX 25 microgrammes, comprimé sécable","LEVOTHYROX 125 microgrammes, comprimé sécable","BISOPROLOL 2,5 mg cp","BISOPROLOL 10 mg cp","ELIQUIS 2,5 mg cp","TAHOR 20 mg, comprimé pelliculé",
 "METFORMINE 850 mg, comprimé","OMEPRAZOLE 20 mg gélule","AMOXICILLINE 1 g, comprimé dispersible","RAMIPRIL 1,25 mg, comprimé","PREVISCAN 20 mg","LASILIX 40 mg, comprimé sécable","ALDACTONE 25 mg, comprimé","XARELTO 15 mg, comprimé pelliculé","LAMICTAL 100 mg, comprimé dispersible","COVERSYL 5 mg cp","NOVATREX 2,5 mg, comprimé","TRAMADOL LP 100 mg cp"]
pos=["1 cp matin et soir pendant 7 jours","1 cp 3 fois par jour","1/2 cp le matin","1-0-1","1/2-0-1/2","1 cp le matin et 2 cp le soir","3/4 cp le soir","1 cp x 3/j pendant 5 jours","1 cp toutes les 8 heures si douleur, max 3 par jour","1 cp/j","2 cp matin, midi et soir","1 cp 1 jour sur 2","1 cp par semaine le lundi",
 "1 cp le matin QSP 1 mois","1 cp à 8h et à 20h","1,5 cp le soir","1 cp au coucher si besoin","2 cp le matin puis 1 cp le soir","1 à 2 cp le soir","0-0-1 pendant 10 jours","1 cp le matin à jeun","4 cp une fois par semaine le jeudi"]
extra=[]
if len(sys.argv)>2:
    q=random.Random(int(sys.argv[2])); ft=fonts+[('Georgia.ttf','Georgia Bold.ttf'),('Trebuchet MS.ttf','Trebuchet MS Bold.ttf'),('Bradley Hand Bold.ttf','Bradley Hand Bold.ttf')]
    for n in range(60):
        it=[(d,q.choice(pos)) for d in q.sample(drugs,5) ]; seen=set(); it=[x for x in it if not (x[0].split()[0] in seen or seen.add(x[0].split()[0]))]
        im=page(0,it,ft[n%7]); mode=n%4
        im={0:lambda:photo(im,900+n),1:lambda:photo(im,900+n,1500),2:lambda:photo(im,900+n,2200,2.2),3:lambda:photo(im,900+n,1900,1.4,.55)}[mode]()
        im.save(f'{out}/x{n:02d}.jpg',quality=[80,60,70,45][mode]); extra.append(it)
    json.dump(extra,open(out+'/x.json','w'),ensure_ascii=False)
for i in range(4):
    p=page(i); p.save(f'{out}/rx{i}-propre.jpg',quality=88)
    if i==0: p.save(f'{out}/rx0-scan.pdf',resolution=300)
    for k in range(3): photo(p,10*i+k).save(f'{out}/rx{i}-photo{k}.jpg',quality=80)
json.dump(rx,open(out+'/rx.json','w'),ensure_ascii=False)

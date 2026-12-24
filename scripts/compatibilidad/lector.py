"""Réplica en Python del lector PaddleOCR de la app (DbNet.kt + PaddleOcrSession.kt)."""
import sys,json,numpy as np,cv2,MNN,MNN.nn as nn,MNN.expr as F
from math import ceil,floor
R=__import__("pathlib").Path(__file__).resolve().parents[2].joinpath("app/src/main/assets/ocr").as_posix()+"/"
rt=nn.create_runtime_manager(({'backend':'CPU','numThread':4,'precision':'high'},))
det=nn.load_module_from_file(R+'paddle_det.mnn',[],[],runtime_manager=rt)
rec=nn.load_module_from_file(R+'paddle-rec-unified/rec.mnn',[],[],runtime_manager=rt)
keys=open(R+'paddle-rec-unified/keys.txt',encoding='utf8').read().splitlines()
def run(m,a):
    a=np.ascontiguousarray(a,np.float32); x=F.placeholder(list(a.shape),F.NCHW,F.float); x.write(a); return F.convert(m.onForward([x])[0],F.NCHW).read()
K=np.array([[0,-.5,0],[-.5,3,-.5],[0,-.5,0]],np.float32)
def order(p):
    s=sorted(p,key=lambda q:q[0]+q[1]); d=sorted(p,key=lambda q:q[1]-q[0]); return [s[0],d[0],s[-1],d[-1]]
def lee(img):
    oh,ow=img.shape[:2]; k=min(1,1920/max(ow,oh)); r=lambda v:max(32,round(v*k/32)*32); w,h=r(ow),r(oh)
    a=(cv2.resize(img,(w,h)).astype(np.float32)/255-[.485,.456,.406])/[.229,.224,.225]
    p=run(det,a.transpose(2,0,1)[None]); p=p.reshape(p.shape[-2:])
    cs,_=cv2.findContours((p>.3).astype(np.uint8)*255,cv2.RETR_LIST,cv2.CHAIN_APPROX_SIMPLE); out=[]
    for c in cs[:1000]:
        q=cv2.minAreaRect(c.astype(np.float32))
        if min(q[1])<3: continue
        m=np.zeros((h,w),np.uint8); cv2.fillPoly(m,[c],1)
        sc=float(p[m>0].mean())
        if sc<.6: continue
        W,H=q[1]; g=W*H*1.1/(2*(W+H)); q=(q[0],(W+2*g,H+2*g),q[2])
        if min(q[1])<5: continue
        pts=[(x*ow/w,y*oh/h) for x,y in cv2.boxPoints(q)]; o=order(pts); D=lambda a,b:float(np.hypot(a[0]-b[0],a[1]-b[1]))
        bw=max(D(o[0],o[1]),D(o[3],o[2])); bh=max(D(o[0],o[3]),D(o[1],o[2])); M=cv2.getPerspectiveTransform(np.float32(o),np.float32([(0,0),(bw,0),(bw,bh),(0,bh)]))
        t=cv2.warpPerspective(img,M,(round(bw),round(bh)))
        if bh>1.5*bw: t=cv2.rotate(t,cv2.ROTATE_90_COUNTERCLOCKWISE)
        t=cv2.resize(t,(max(1,round(48*t.shape[1]/t.shape[0])),48),interpolation=cv2.INTER_AREA if t.shape[0]>48 else cv2.INTER_CUBIC)
        t=cv2.filter2D(t,-1,K); l=run(rec,((t.astype(np.float32)/255-.5)/.5).transpose(2,0,1)[None]); l=l.reshape(-1,max(l.shape))if l.shape[-1]!=len(keys)+2 else l.reshape(-1,l.shape[-1])
        b=l.argmax(-1);v=l.max(-1); s='';pr=0;cf=[];ch=[]
        for i,x in enumerate(b):
            if x and x!=pr: ch.append((len(s),round((i+.5)/len(b),4))); s+=keys[x-1] if x-1<len(keys) else ' '; cf.append(float(v[i]))
            pr=x
        if s: xs=[q[0] for q in pts];ys=[q[1] for q in pts]; out.append(dict(t=s,c=round(float(np.mean(cf)),3),s=round(sc,3),b=[int(max(0,min(xs))),int(max(0,min(ys))),int(min(ow,max(xs))),int(min(oh,max(ys)))],q=[[round(float(x),1),round(float(y),1)] for x,y in pts],v=bool(bh>1.5*bw),f=ch))
    return sorted(out,key=lambda d:(d['b'][1],d['b'][0]))
if __name__=='__main__':
    for f in sys.argv[1:]:
        print('==',f)
        for d in lee(cv2.cvtColor(cv2.imread(f),cv2.COLOR_BGR2RGB)): print(d['c'],d['s'],d['b'],repr(d['t']))

// Llama a las mismas funciones JNI que usa la app, con un JNIEnv mínimo, y guarda cada resultado. Lo usa comparar.sh.
#include <jni.h>
#include <dlfcn.h>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <cmath>
#include <string>
#include <vector>
#include <time.h>
typedef jlong L;
static void* H; static FILE* out; static JNIEnv* E; static std::vector<double> last;
template<class F> F S(const char* n){ std::string s=std::string("Java_org_opencv_")+n; F f=(F)dlsym(H,s.c_str()); if(!f){printf("falta %s\n",n);exit(2);} return f; }
static double now(){timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return t.tv_sec*1e3+t.tv_nsec/1e6;}
static L mk(int r,int c,int t){return S<L(*)(JNIEnv*,jclass,jint,jint,jint)>("core_Mat_n_1Mat__III")(E,0,r,c,t);}
static L mk0(){return S<L(*)(JNIEnv*,jclass)>("core_Mat_n_1Mat__")(E,0);}
static unsigned char* dat(L m){return (unsigned char*)S<L(*)(JNIEnv*,jclass,L)>("core_Mat_n_1dataAddr")(E,0,m);}
static int rows(L m){return S<jint(*)(JNIEnv*,jclass,L)>("core_Mat_n_1rows")(E,0,m);}
static int cols(L m){return S<jint(*)(JNIEnv*,jclass,L)>("core_Mat_n_1cols")(E,0,m);}
static int typ(L m){return S<jint(*)(JNIEnv*,jclass,L)>("core_Mat_n_1type")(E,0,m);}
static int esz(int t){static int d[]={1,1,2,2,4,4,8,2};return d[t&7]*((t>>3)+1);}
static void save(const char* n,L m){int h=rows(m),w=cols(m),t=typ(m);fprintf(out,"%s %d %d %d\n",n,h,w,t);fwrite(dat(m),1,(size_t)h*w*esz(t),out);fputc('\n',out);}
static void savev(const char* n){fprintf(out,"%s 1 %zu 6\n",n,last.size());fwrite(last.data(),8,last.size(),out);fputc('\n',out);}
template<class F> static void timed(const char* n,int k,F f){double b=1e9,t=0;for(int i=0;i<k;i++){double a=now();f();double d=now()-a;b=d<b?d:b;t+=d;}printf("%-28s min %8.3f ms  media %8.3f ms\n",n,b,t/k);}
int main(int ac,char**av){
  H=dlopen(av[1],RTLD_NOW); if(!H){printf("%s\n",dlerror());return 1;}
  static JNINativeInterface I; memset(&I,0,sizeof I);
  I.NewDoubleArray=[](JNIEnv*,jsize n)->jdoubleArray{last.assign(n,0);return (jdoubleArray)&last;};
  I.SetDoubleArrayRegion=[](JNIEnv*,jdoubleArray,jsize a,jsize n,const jdouble*v){for(int i=0;i<n;i++)last[a+i]=v[i];};
  static JNIEnv env; env.functions=&I; E=&env;
  out=fopen(av[3],"wb"); int K=ac>4?atoi(av[4]):1;
  FILE* f=fopen(av[2],"rb"); int hd[2]; fread(hd,4,2,f); int W=hd[0],Hh=hd[1];
  L img=mk(Hh,W,24); fread(dat(img),1,(size_t)W*Hh*4,f); fclose(f);
  auto cvt=S<void(*)(JNIEnv*,jclass,L,L,jint)>("imgproc_Imgproc_cvtColor_12");
  auto rsz=S<void(*)(JNIEnv*,jclass,L,L,jdouble,jdouble,jdouble,jdouble,jint)>("imgproc_Imgproc_resize_10");
  auto thr=S<jdouble(*)(JNIEnv*,jclass,L,L,jdouble,jdouble,jint)>("imgproc_Imgproc_threshold_10");
  auto fnd=S<void(*)(JNIEnv*,jclass,L,L,L,jint,jint)>("imgproc_Imgproc_findContours_11");
  auto mar=S<jdoubleArray(*)(JNIEnv*,jclass,L)>("imgproc_Imgproc_minAreaRect_10");
  auto gpt=S<L(*)(JNIEnv*,jclass,L,L)>("imgproc_Imgproc_getPerspectiveTransform_11");
  auto wrp=S<void(*)(JNIEnv*,jclass,L,L,L,jdouble,jdouble)>("imgproc_Imgproc_warpPerspective_13");
  auto rot=S<void(*)(JNIEnv*,jclass,L,L,jint)>("core_Core_rotate_10");
  auto fil=S<void(*)(JNIEnv*,jclass,L,L,jint,L)>("imgproc_Imgproc_filter2D_13");
  auto ply=S<void(*)(JNIEnv*,jclass,L,L,jdouble,jdouble,jdouble,jdouble)>("imgproc_Imgproc_fillPoly_13");
  auto men=S<jdoubleArray(*)(JNIEnv*,jclass,L,L)>("core_Core_mean_10");
  auto aff=S<void(*)(JNIEnv*,jclass,L,L,L,jdouble,jdouble,jint,jint,jdouble,jdouble,jdouble,jdouble)>("imgproc_Imgproc_warpAffine_10");
  L bgr=mk0(),gray=mk0(),small=mk0(),big=mk0(),bin=mk0();
  timed("cvtColor RGBA2BGR",K,[&]{cvt(E,0,img,bgr,3);}); save("bgr",bgr);
  timed("cvtColor BGR2GRAY",K,[&]{cvt(E,0,bgr,gray,6);}); save("gris",gray);
  timed("resize AREA",K,[&]{rsz(E,0,img,small,W*.4,Hh*.4,0,0,3);}); save("area",small);
  L crop=mk(30,300,24); for(int y=0;y<30;y++)memcpy(dat(crop)+y*1200,dat(img)+((size_t)(Hh/3+y)*W+W/4)*4,1200);
  timed("resize CUBIC",K*20,[&]{rsz(E,0,crop,big,480,48,0,0,2);}); save("cubica",big);
  L prob=mk(Hh,W,5); {float*p=(float*)dat(prob);unsigned char*g=dat(gray);for(size_t i=0;i<(size_t)W*Hh;i++)p[i]=g[i]/255.f;}
  L probBin=mk0(); timed("threshold",K,[&]{thr(E,0,prob,probBin,0.55,255,0);}); save("umbral",probBin);
  L b8=mk(Hh,W,0); {float*p=(float*)dat(probBin);for(size_t i=0;i<(size_t)W*Hh;i++)dat(b8)[i]=p[i]>0?255:0;}
  L cont=mk0(),hier=mk0(); timed("findContours",K,[&]{fnd(E,0,b8,cont,hier,1,2);});
  int n=rows(cont); int* q=(int*)dat(cont); fprintf(out,"contornos 1 %d 4\n",n); fwrite(&n,4,1,out);fputc('\n',out);
  double tm=now(); int done=0;
  for(int i=0;i<n&&done<400;i++){L c=((L)q[2*i]<<32)|(unsigned)q[2*i+1];int r=rows(c);if(r<4)continue;save("contorno",c);
    L c2=mk(r,1,13);for(int k=0;k<2*r;k++)((float*)dat(c2))[k]=((int*)dat(c))[k];mar(E,0,c2);savev("rect");
    if(done<60){L mask=mk(Hh/8,W/8,0);memset(dat(mask),0,(size_t)(Hh/8)*(W/8));L pts=mk(1,1,12);((int*)dat(pts))[0]=q[2*i];((int*)dat(pts))[1]=q[2*i+1];ply(E,0,mask,pts,1,0,0,0);save("poligono",mask);
      L sub=mk(Hh/8,W/8,5);memcpy(dat(sub),dat(prob),(size_t)(Hh/8)*(W/8)*4);men(E,0,sub,mask);savev("media");}
    done++;}
  printf("%-28s %8.3f ms (%d)\n","minAreaRect y máscaras",now()-tm,done);
  L ker=mk(3,3,5);float kv[]={0,-.5,0,-.5,3,-.5,0,-.5,0};memcpy(dat(ker),kv,36);
  double tw=0;
  for(int i=0;i<40;i++){float x=W*(.05f+.02f*i),y=Hh*(.05f+.02f*i),w=120+11*i,h=22+i%30,s=(i%9-4)*.02f*w;
    L a=mk(4,1,13),b=mk(4,1,13);float av2[]={x,y,x+w,y+s,x+w,y+h+s,x,y+h},bv[]={0,0,w,0,w,h,0,h};memcpy(dat(a),av2,32);memcpy(dat(b),bv,32);
    double t0=now(); L m=gpt(E,0,a,b);L d=mk0();wrp(E,0,img,d,m,(int)w,(int)h);tw+=now()-t0;save("matriz",m);save("recorte",d);
    L r=mk0();rsz(E,0,d,r,(int)(w*48/h),48,0,0,h>48?3:2);fil(E,0,r,r,-1,ker);save("tira",r);L o=mk0();rot(E,0,d,o,2);save("girado",o);}
  printf("%-28s %8.3f ms (40)\n","warpPerspective",tw);
  timed("filter2D",K*20,[&]{L c=mk0();fil(E,0,big,c,-1,ker);}); 
  L am=mk(2,3,6);double av3[]={1.02,.05,-7.3,-.04,.97,5.6};memcpy(dat(am),av3,48);
  L ad=mk0();timed("warpAffine",K,[&]{aff(E,0,bgr,ad,am,640,360,1,1,0,0,0,0);});save("afin",ad);
  fclose(out);puts("fin");}

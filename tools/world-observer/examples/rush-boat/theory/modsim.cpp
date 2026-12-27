// Module-order model: the builder works through real route modules one after another.
// modsim sim MODULES ORDER  |  modsim opt MODULES ORDER SEED SEC
#include <bits/stdc++.h>
using namespace std;
enum{CU,PB,CO,SA,TI,TH,GR,SI,MG,PL,PH,SU,NR};
const char*RN[]={"copper","lead","coal","sand","titanium","thorium","graphite","silicon","metaglass","plastanium","phase-fabric","surge-alloy"};
typedef array<double,NR> V;
struct Eff{int mod=-1;vector<string> ns;vector<int> need;V f{};double pw=0;int grp=0;double n=1;bool local=false;bool drill=false;};
struct Mod{string id;double w=0;int blocks=0;V bill{},refund{};vector<int> eff;string ms;vector<int> dep,kill;vector<string> ks;int mine=0;bool opt=false;double fixed=0;double px=-1,py=-1;};
struct Alt{vector<int> need,unt;int sink;vector<pair<double,int>> cap;};
struct Drl{int mod,k;double r;int pw,grp;vector<Alt> alt;};
struct PV{int mod,kill;double gen,use,cap;int mask,craft;};vector<PV> PN;vector<pair<int,int>> PE,PA;
vector<Drl> D;map<string,int> SK;vector<Mod> M;vector<Eff> E;map<string,int> ID;
double K_BLOCK=.026,OVH=.15,MINE=3.5,LAG=4,POLY=.33,WLAG=14;int HZ=520;
enum{XD0=0,XD1=NR,XE=2*NR,XC=3*NR,XTH=4*NR,XLAG,XWLAG,XPOLY,XKB,XOVH,XMINE,XBF,XBN,XCAP,XCAPT,XTRAV,XRAMP,XN};
vector<double> X(XN,1.0);string xname(int i){static const char*z[]={"thermal","LAG","WLAG","POLY","K_BLOCK","OVH","MINE","boostfuel","boost","cap5","cap11","TRAV","RAMP"};if(i<XTH)return string(i<XD1?"mech_":i<XE?"drill_":i<XC?"make_":"use_")+RN[i%NR];return z[i-XTH];}
int rid(const string&s){for(int i=0;i<NR;i++)if(s==RN[i])return i;return -1;}
vector<string> DL,PL_;
void load(const char*fn){ifstream in(fn);string l;vector<vector<string>> deps;
  while(getline(in,l)){if(l.empty()||l[0]=='#')continue;stringstream ss(l);string k;ss>>k;
    if(k=="param"){string n;double x;ss>>n>>x;if(n=="K_BLOCK")K_BLOCK=x;if(n=="OVH")OVH=x;if(n=="MINE")MINE=x;if(n=="LAG")LAG=x;if(n=="POLY")POLY=x;if(n=="WLAG")WLAG=x;}
    else if(k=="mod"){Mod m;ss>>m.id>>m.w>>m.blocks>>m.mine;string t;deps.push_back({});while(ss>>t){auto e=t.find('=');string a=t.substr(0,e),b=t.substr(e+1);
        if(a=="ms")m.ms=b;else if(a=="dep")deps.back().push_back(b);else if(a=="kill")m.ks.push_back(b);else if(a=="opt")m.opt=true;else if(a=="px")m.px=stod(b);else if(a=="py")m.py=stod(b);else if(a=="fixed")m.fixed=stod(b);else if(a[0]=='+')m.refund[rid(a.substr(1))]=stod(b);else if(rid(a)>=0)m.bill[rid(a)]=stod(b);}
      ID[m.id]=M.size();M.push_back(m);}
    else if(k=="drl")DL.push_back(l);else if(k=="pv")PL_.push_back(l);else if(k=="pa"){int x,y;ss>>x>>y;PA.push_back({x,y});}else if(k=="pe"){int x,y;ss>>x>>y;PE.push_back({x,y});}else if(k=="eff"){string id;ss>>id;Eff e;string t;while(ss>>t){auto q=t.find('=');string a=t.substr(0,q),b=t.substr(q+1);if(a=="pw")e.pw=stod(b);else if(a=="grp")e.grp=stoi(b);else if(a=="n")e.n=stod(b);else if(a=="need")e.ns.push_back(b);else if(rid(a)>=0)e.f[rid(a)]=stod(b);}
      if(!ID.count(id)){cerr<<"eff? "<<id<<endl;exit(1);}e.mod=ID[id];M[ID[id]].eff.push_back(E.size());E.push_back(e);}}
  auto lst=[&](const string&s){vector<int> v;stringstream q(s);string w;while(getline(q,w,','))if(ID.count(w))v.push_back(ID[w]);else if(!w.empty())v.push_back(-1);return v;};
  for(auto&l:PL_){stringstream ss(l);string k,m,z;PV p;ss>>k>>m>>z>>p.gen>>p.use>>p.cap>>p.mask>>p.craft;p.mod=ID.count(m)?ID[m]:-1;p.kill=ID.count(z)?ID[z]:-1;PN.push_back(p);}
  for(auto&l:DL){stringstream ss(l);string k,id,it,t;Drl d;ss>>k>>id>>it>>d.r>>d.pw>>d.grp;d.mod=ID[id];d.k=rid(it);while(ss>>t){vector<string> p;string w;stringstream q(t);while(getline(q,w,'/'))p.push_back(w);p.resize(4);Alt a;a.need=lst(p[0]);a.unt=lst(p[3]);if(!SK.count(p[1]))SK.emplace(p[1],SK.size());a.sink=SK[p[1]];{stringstream z(p[2]);string y;while(getline(z,y,'+'))a.cap.push_back({stod(y),stoi(y.substr(y.find(':')+1))});}d.alt.push_back(a);}D.push_back(d);}
  for(size_t i=0;i<M.size();i++)for(auto&d:deps[i])if(ID.count(d))M[i].dep.push_back(ID[d]);
  for(auto&e:E)for(auto&n:e.ns)e.need.push_back(ID.count(n)?ID[n]:-1);
  for(auto&m:M)for(auto&k:m.ks)if(ID.count(k))m.kill.push_back(ID[k]);}
struct Out{double t4=1e9,rel=1e9;vector<double> fin;vector<V> stock,gross;vector<double> sat,pw;};
bool FULL=false;
double sim(const vector<int>&q,Out*o=nullptr){
  V s{};s[CU]=640;s[PB]=550;s[GR]=35;s[SI]=185;s[MG]=50;const double dt=.5;
  static vector<pair<double,int>> act;act.clear();double polyAt=1e9,dome=1e9,P[5]={1e9,1e9,1e9,1e9,1e9};double bat=0;size_t h=0;double cx=28,cy=28;double prog=0;double t4=1e9;double wait=1.0;
  if(o){o->fin.assign(q.size(),0);}
  static vector<int> comp,mrep;comp.assign(PN.size(),-1);mrep.clear();static vector<double> vb,cb,ccap,cg,cd,cs,util;vb.assign(PN.size(),0);cb.clear();ccap.clear();cg.clear();cd.clear();cs.clear();util.assign(M.size(),1);bool pdirty=true;double pb0=0;
  static vector<double> doneAt;doneAt.assign(M.size(),1e9);static vector<char> dead;dead.assign(M.size(),0);static vector<vector<pair<int,double>>> cur;cur.assign(D.size(),{});V df{};bool dirty=true;double lastk[6]={-1,-1,-1,-1,-1,-1};
  static vector<char> on;on.assign(E.size(),0);double T4B=1e9;V fed{};bool filled=false;double tf=1e9;
  for(double t=0;t<HZ;t+=dt){
    for(size_t i=0;i<act.size();)if(act[i].first<=t){on[act[i].second]=1;act[i]=act.back();act.pop_back();}else i++;
    double bo[32];double pb[5]={1,1,1,1,1};double fuelled=s[PH]>5?1:0;
    for(int g=1;g<5;g++)if(t>=P[g]){pb[g]=fuelled?2.25*X[XBF]:1.5*X[XBN];if(fuelled)s[PH]-=.15*dt;}
    double db=1;if(t>=dome){db=2.5;s[PH]=max(0.,s[PH]-.25*dt);s[SI]=max(0.,s[SI]-.25*dt);}
    for(int m=0;m<32;m++){bo[m]=m&8?db:1;for(int g=1;g<5;g++)if(m&(g==4?16:1<<(g-1)))bo[m]=max(bo[m],pb[g]);}
    double gen=0,sat=1;
    if(pdirty||fmod(t,4)<dt/2||pb0!=pb[1]+pb[2]+pb[3]+pb[4]+db){
      if(pdirty){for(size_t i=0;i<PN.size();i++)if(comp[i]>=0&&ccap[comp[i]]>0)vb[i]=cb[comp[i]]*PN[i].cap/ccap[comp[i]];
        static vector<int> par;par.resize(PN.size());iota(par.begin(),par.end(),0);auto F=[&](int x){while(par[x]!=x)x=par[x]=par[par[x]];return x;};
        static vector<char> al;al.assign(PN.size(),0);for(size_t i=0;i<PN.size();i++)al[i]=PN[i].mod>=0&&doneAt[PN[i].mod]<=t&&!(PN[i].kill>=0&&doneAt[PN[i].kill]<=t);
        for(auto&e:PE)if(al[e.first]&&al[e.second])par[F(e.first)]=F(e.second);
        for(auto&e:PA)if(al[e.first]&&al[e.second]&&doneAt[PN[e.second].mod]<=doneAt[PN[e.first].mod])par[F(e.first)]=F(e.second);
        int nc=0;static vector<int> idc;idc.assign(PN.size(),-1);for(size_t i=0;i<PN.size();i++){comp[i]=-1;if(!al[i]){vb[i]=0;continue;}int r=F(i);if(idc[r]<0)idc[r]=nc++;comp[i]=idc[r];}
        cb.assign(nc,0);ccap.assign(nc,0);cg.assign(nc,0);cd.assign(nc,0);cs.assign(nc,1);for(size_t i=0;i<PN.size();i++)if(comp[i]>=0){cb[comp[i]]+=vb[i];ccap[comp[i]]+=PN[i].cap;}
        mrep.assign(M.size(),-1);static vector<double> mu;mu.assign(M.size(),0);for(size_t i=0;i<PN.size();i++)if(comp[i]>=0&&PN[i].use>mu[PN[i].mod]){mu[PN[i].mod]=PN[i].use;mrep[PN[i].mod]=i;}}
      pdirty=false;pb0=pb[1]+pb[2]+pb[3]+pb[4]+db;fill(cg.begin(),cg.end(),0);fill(cd.begin(),cd.end(),0);
      for(size_t i=0;i<PN.size();i++)if(comp[i]>=0){auto&p=PN[i];cg[comp[i]]+=p.gen*bo[p.mask]*(p.gen>6&&p.gen<7?X[XTH]:1);cd[comp[i]]+=p.use*bo[p.mask]*(p.craft?.1+.9*util[p.mod]:1);}}
    double dm=0,gv=0;for(size_t k=0;k<cg.size();k++){gen+=cg[k];if(cg[k]>=cd[k]){cb[k]=min(ccap[k],cb[k]+(cg[k]-cd[k])*dt);cs[k]=1;}else{double u=min(cb[k],(cd[k]-cg[k])*dt);cb[k]-=u;cs[k]=(cg[k]*dt+u)/(cd[k]*dt);}dm+=cd[k];gv+=cs[k]*cd[k];}
    if(dm>0)sat=gv/dm;auto SM=[&](int m){int r=mrep.empty()?-1:mrep[m];return r<0||comp[r]<0?1.:cs[comp[r]];};
    static vector<char> ok;ok.assign(E.size(),0);for(size_t i=0;i<E.size();i++)if(on[i]){ok[i]=1;for(int n:E[i].need)if(n<0||doneAt[n]+LAG*X[XLAG]>t||dead[n])ok[i]=0;}
    V g{};
    {bool ch=dirty||fmod(t,4)<dt/2;for(int g=1;g<5;g++)if(lastk[g]!=pb[g]){ch=true;lastk[g]=pb[g];}if(t>=dome&&t-dome<=dt)ch=true;if(fabs(lastk[5]-sat)>.02){ch=true;lastk[5]=sat;}
     if(ch){dirty=false;static vector<double> lo,cp;lo.assign(SK.size(),0);cp.assign(SK.size(),0);df=V{};
      auto dn=[&](int m){return m>=0&&doneAt[m]+LAG*X[XLAG]<=t;};static vector<double> fl;fl.assign(D.size(),0);
      for(size_t i=0;i<D.size();i++){auto&d=D[i];auto&c=cur[i];c.clear();if(!dn(d.mod)||dead[d.mod])continue;
        for(auto&a:d.alt){bool ok=true;for(int x:a.need)ok&=dn(x);for(int x:a.unt)if(x>=0&&doneAt[x]<=t)ok=false;if(!ok)continue;bool dup=false;for(auto&z:c)if(z.first==a.sink)dup=true;if(!dup)c.push_back({a.sink,0});double cc=1e9;for(auto&y:a.cap)cc=min(cc,y.first*bo[y.second]*(y.first<6?X[XCAP]:X[XCAPT]));cp[a.sink]=max(cp[a.sink],cc);}
        fl[i]=min(1.,.3+.7*(t-doneAt[d.mod])/(15*X[XRAMP]))*d.r*X[(d.pw?XD1:XD0)+d.k]*(d.grp?bo[d.grp]:1)*(d.pw?SM(d.mod):1);for(auto&z:c){z.second=fl[i]/c.size();lo[z.first]+=z.second;}}
      for(int it=0;it<3;it++){static vector<double> l2;l2.assign(lo.size(),0);
        for(size_t i=0;i<D.size();i++){auto&c=cur[i];double left=fl[i];double sp=0;for(auto&z:c){if(lo[z.first]>cp[z.first])z.second*=cp[z.first]/lo[z.first];left-=z.second;if(lo[z.first]<cp[z.first])sp+=1;}
          if(left>1e-6&&sp>0)for(auto&z:c)if(lo[z.first]<cp[z.first])z.second+=left/sp;for(auto&z:c)l2[z.first]+=z.second;}
        lo=l2;}
      for(size_t i=0;i<D.size();i++)for(auto&z:cur[i])df[D[i].k]+=z.second*(lo[z.first]>cp[z.first]?cp[z.first]/lo[z.first]:1);}
     for(int k=0;k<NR;k++){s[k]+=df[k]*dt;g[k]+=df[k];}}
    for(size_t i=0;i<E.size();i++)if(ok[i]){auto&e=E[i];double b=e.grp?bo[e.grp]:1;double u=e.n*b*(e.pw>0||e.f[SI]>0?SM(e.mod):1);
      double lim=1;for(int k=0;k<NR;k++)if(e.f[k]<0){double keep=k==CO&&e.f[GR]>0?40:0;lim=min(lim,max(0.,s[k]-keep)/(-e.f[k]*X[XC+k]*u*dt+1e-9));}
      if(e.f[MG]>0&&s[MG]>(e.f[SA]<0?220:600))lim=0;if(e.f[SU]>0&&s[SU]>250)lim=0;
      u*=min(1.,lim);if(e.pw>0)util[e.mod]=min(1.,lim);for(int k=0;k<NR;k++){double d=e.f[k]*u*dt*(e.f[k]>0?X[XE+k]:X[XC+k]);s[k]+=d;if(d>0)g[k]+=d/dt;}}
    {int mk=h<q.size()?M[q[h]].mine:0;if(mk==1){s[CU]+=MINE*X[XMINE]*dt;g[CU]+=MINE*X[XMINE];}else if(mk==2){s[PB]+=MINE*X[XMINE]*dt;g[PB]+=MINE*X[XMINE];}}
    double left=dt;
    while(left>1e-9&&h<q.size()){Mod&m=M[q[h]];
      if(wait>0){double u=min(wait,left);wait-=u;left-=u;continue;}
      double np=t>=polyAt?min(3.,1+(t-polyAt)/12.):0;double sp=1+POLY*X[XPOLY]*np;double W=(m.w+m.blocks*K_BLOCK*X[XKB])/sp+m.fixed;if(W<1e-6)W=1e-6;
      double f=min(1-prog,left/W);for(int k=0;k<NR;k++)if(m.bill[k]>0)f=min(f,s[k]/m.bill[k]);
      f=max(0.,f);prog+=f;for(int k=0;k<NR;k++)s[k]-=f*m.bill[k];left-=max(f*W,0.);
      if(prog>1-1e-7){double now=t+dt-left;for(int k=0;k<NR;k++)s[k]+=m.refund[k];if(o)o->fin[h]=now;
        doneAt[q[h]]=now;for(int x:m.kill)dead[x]=1;dirty=true;pdirty=true;
        for(int x:m.kill)for(int e:M[x].eff){on[e]=0;for(auto&z:act)if(z.second==e)z.first=1e9;}
        for(int e:m.eff)act.push_back({now+LAG*X[XLAG]+(E[e].f[PH]>0?WLAG*X[XWLAG]:0),e});
        if(m.ms=="poly")polyAt=now+17;if(m.ms=="dome")dome=now;if(m.ms=="P1")P[1]=now;if(m.ms=="P2")P[2]=now;if(m.ms=="P3")P[3]=now;if(m.ms=="P4")P[4]=now;
        if(m.ms=="T4"){t4=now;}
        if(m.px>=0){cx=m.px;cy=m.py;}h++;prog=0;wait=OVH*X[XOVH];if(h<q.size()&&M[q[h]].px>=0)wait+=.03*X[XTRAV]*hypot(M[q[h]].px-cx,M[q[h]].py-cy);}
      else if(f*W<left)break;}
    for(auto&x:s)x=min(x,4000*4.);
    if(o){o->stock.push_back(s);o->gross.push_back(g);o->sat.push_back(sat);o->pw.push_back(gen);}
    if(t4<1e8){if(o)o->t4=t4;
      // the unit's own cargo after T4: 850 Si, 750 Ti, 650 Pl; measured 24.7 s when stocked
      double lack=0;double r[3]={max(1.,g[SI]),max(1.,g[TI]),max(1.,g[PL])};double n[3]={850,750,650};int k3[3]={SI,TI,PL};for(int i=0;i<3;i++)lack=max(lack,(n[i]-s[k3[i]])/r[i]-12);
      return t4+24.7+max(0.,lack);}
  }
  double rem=0;for(size_t i=h;i<q.size();i++)rem+=1+M[q[i]].w;return HZ+100+rem;
}
struct Case{vector<PV> PN;vector<pair<int,int>> PE,PA;vector<Mod> M;vector<Eff> E;map<string,int> ID;vector<Drl> D;map<string,int> SK;vector<int> q;vector<double> real;string n;};
void swapin(Case&c){swap(M,c.M);swap(PN,c.PN);swap(PE,c.PE);swap(PA,c.PA);swap(E,c.E);swap(ID,c.ID);swap(D,c.D);swap(SK,c.SK);}
double cost(Case&c,double*t4e=nullptr){swapin(c);Out o;sim(c.q,&o);swapin(c);double s=0,n=0;double pm=0,pr=0;for(size_t i=0;i<c.q.size();i++){if(c.real[i]<=0)continue;double m=o.fin[i]>0?o.fin[i]:HZ;s+=.5*min(60.,fabs(m-c.real[i]))+1.5*min(20.,fabs((m-pm)-(c.real[i]-pr)));n++;pm=m;pr=c.real[i];}double e=c.real.back()>0?(o.t4<1e8?o.t4:HZ)-c.real.back():0;if(t4e)*t4e=e;return s/n+.25*min(80.,fabs(e));}
int fit(int a,char**b){ // fit DIR SEED SEC XFILE train.. -- hold..
  mt19937 R(atoi(b[3]));double sec=atof(b[4]);vector<Case> tr,ho;bool h=false;
  for(int i=6;i<a;i++){string n=b[i];if(n=="--"){h=true;continue;}M.clear();E.clear();PN.clear();PE.clear();PA.clear();PL_.clear();ID.clear();D.clear();SK.clear();DL.clear();string p=string(b[2])+"/"+n;load((p+".mod").c_str());Case c;c.n=n;ifstream o(p+".ord"),f(p+".fin");string w;map<string,double> r;double t;while(f>>w>>t)r[w]=t;while(o>>w){c.q.push_back(ID[w]);c.real.push_back(r.count(w)?r[w]:0);}swapin(c);(h?ho:tr).push_back(c);}
  {ifstream x(b[5]);string w;double v;while(x>>w){if(w[0]=='#'){getline(x,w);continue;}x>>v;for(int i=0;i<XN;i++)if(xname(i)==w)X[i]=v;}}
  auto tot=[&](vector<Case>&v){double s=0;for(auto&c:v)s+=cost(c);double pr=0;for(int i=0;i<XN;i++)pr+=pow(log(X[i])/(i>=XTH+1&&i<=XTH+6?.6:.2),2);return s/v.size()+.05*pr;};
  double cur=tot(tr),best=cur;auto bx=X;fprintf(stderr,"start %.3f hold %.3f\n",cur,ho.empty()?0:tot(ho));auto t0=chrono::steady_clock::now();long it=0;normal_distribution<double> N;
  while(true){double e=chrono::duration<double>(chrono::steady_clock::now()-t0).count()/sec;if(e>1)break;it++;auto o=X;int k=1+R()%3;for(int j=0;j<k;j++){int i=R()%XN;X[i]=min(4.,max(.25,X[i]*exp(N(R)*(R()%3?.05:.2))));}
    double c=tot(tr);double T=.15*(1-e);if(c<cur||exp((cur-c)/(T+1e-9))*4294967296.>R()){cur=c;if(c<best){best=c;bx=X;}}else X=o;}
  X=bx;printf("# fit %.3f hold %.3f its %ld\n",tot(tr),ho.empty()?0:tot(ho),it);for(auto*v:{&tr,&ho}){printf("# %s",v==&tr?"train":"hold");for(auto&c:*v){double e;cost(c,&e);printf(" %s:%+.0f",c.n.c_str(),e);}puts("");}
  for(int i=0;i<XN;i++)if(fabs(X[i]-1)>.004)printf("%s %.3f\n",xname(i).c_str(),X[i]);return 0;}
int main(int a,char**b){if(string(b[1])=="fit")return fit(a,b);{ifstream x(getenv("PARAMS")?getenv("PARAMS"):"");string w;double v;while(x>>w){if(w[0]=='#'){getline(x,w);continue;}x>>v;for(int i=0;i<XN;i++)if(xname(i)==w)X[i]=v;}}load(b[2]);vector<int> q;{ifstream in(b[3]);string w;while(in>>w){if(!ID.count(w)){cerr<<"order? "<<w<<endl;continue;}q.push_back(ID[w]);}}
  if(string(b[1])=="sim"){Out o;double r=sim(q,&o);printf("T4 %.1f rel %.1f\n",o.t4,r);if(a>4){for(size_t i=0;i<q.size();i++)printf("fin %s %.1f\n",M[q[i]].id.c_str(),o.fin[i]);
      for(size_t i=0;i<o.stock.size();i+=40){printf("t%d",(int)(i/2));for(int k=0;k<NR;k++)printf(" %.0f|%.1f",o.stock[i][k],o.gross[i][k]);printf(" pw%.0f sat%.2f\n",o.pw[i],o.sat[i]);}}return 0;}
  mt19937 R(atoi(b[4]));double sec=atof(b[5]);
  auto ok=[&](const vector<int>&n){static vector<int> pos;pos.assign(M.size(),-1);for(size_t i=0;i<n.size();i++)pos[n[i]]=i;for(int x:n)for(int d:M[x].dep)if(pos[d]>pos[x]||pos[d]<0)return false;return true;};
  if(!ok(q)){for(size_t i=0;i<q.size();i++)for(int d:M[q[i]].dep){int p=find(q.begin(),q.end(),d)-q.begin();if(p>(int)i)fprintf(stderr,"dep %s after %s\n",M[d].id.c_str(),M[q[i]].id.c_str());}}
  double cur=sim(q),best=cur;auto bq=q;auto t0=chrono::steady_clock::now();long it=0;double T=3;double TT=getenv("TEMP")?atof(getenv("TEMP")):4;
  while(true){if(it%64==0){double e=chrono::duration<double>(chrono::steady_clock::now()-t0).count()/sec;if(e>1)break;T=TT*pow(.02,e);}it++;auto n=q;int L=n.size(),r=R()%100;
    if(r<60){int i=R()%L,len=r<42?1:1+R()%4;len=min(len,L-i);vector<int> c(n.begin()+i,n.begin()+i+len);n.erase(n.begin()+i,n.begin()+i+len);int j=i+(int)((R()%2?1:-1)*(1+(int)(R()%(R()%3?8:45))));j=max(0,min((int)n.size(),j));n.insert(n.begin()+j,c.begin(),c.end());}
    else if(r<78){int i=R()%L;if(!M[n[i]].opt)continue;n.erase(n.begin()+i);}
    else{int x=R()%M.size();if(!M[x].opt||find(n.begin(),n.end(),x)!=n.end())continue;n.insert(n.begin()+R()%(L+1),x);}
    if(!ok(n))continue;double c=sim(n);if(c<=cur||exp((cur-c)/T)*4294967296.>R()){q=n;cur=c;if(c<best){best=c;bq=n;}}}
  printf("# %.1f its %ld\n",best,it);for(int x:bq)printf("%s\n",M[x].id.c_str());}

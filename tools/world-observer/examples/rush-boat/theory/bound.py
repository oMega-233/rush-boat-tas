"""Growth LP/MILP for the Fish rush: which technology order minimises the first Sei time."""
import sys,collections,argparse,json
import numpy as np, scipy.sparse as sp
from scipy.optimize import milp, LinearConstraint, Bounds
HERE=__import__('os').path.dirname(__import__('os').path.abspath(__file__))
with open(HERE+'/costs.tsv') as costs:
    rows=[l.rstrip('\n').split('\t') for l in costs]
vec=lambda s:{k:float(v) for k,v in (x.split('=') for x in s.split(',') if x)}
BL={r[1]:dict(work=float(r[2]),size=int(r[3]),power=float(r[5]),cost=vec(r[6])) for r in rows if r[0]=='block'}
CR={r[1]:vec(r[2]) for r in rows if r[0]=='craft'}
DR={(r[1],r[2]):(float(r[3]),float(r[4]),float(r[5])) for r in rows if r[0]=='drill'}
DEP={r[1]:float(r[2]) for r in rows if r[0]=='deposit'}
def add(a,b,m=1):
    a=dict(a)
    for k,v in b.items(): a[k]=a.get(k,0)+m*v
    return a
def build(opt):
    T={}  # name -> cost, work, flow, lag, int, tiles, ore
    def tech(name,block,flow,lag,extra={},xwork=0,integer=False,ore=None,boost=True):
        integer=integer or name in opt.ints
        b=BL[block]; f=dict(flow); f['power']=f.get('power',0)-b['power']
        T[name]=dict(cost=add(b['cost'],extra),work=b['work']+xwork,flow=f,lag=lag,int=integer,area=b['size']**2,ore=ore,boost=boost)
    belt={'copper':6}
    cov=opt.cov
    for (b,o),(r,w,wat) in DR.items():
        if o=='scrap': continue
        n=BL[b]['size']**2*cov
        x=belt if n<9 else {'copper':12,'lead':10,'titanium':5}
        if b=='laser-drill' or b=='blast-drill': x=add(x,{'copper':4,'lead':12})
        lag=12 if b in('mechanical-drill','pneumatic-drill') else 10
        tech(f'{b[:5]}:{o}',b,{o:n*r},lag,x,.05,ore=(o,n))
        tech(f'{b[:5]}w:{o}',b,{o:n*r*w,'water':-wat},lag,add(x,{'metaglass':3}),.1,ore=(o,n))
    tech('pump','mechanical-pump',{'water':7},3,{'metaglass':4},.05)
    tech('tar','mechanical-pump',{'oil':7},3,{'metaglass':4},.05,ore=('oil',1))
    if opt.impulse: tech('tar9','impulse-pump',{'oil':9*13.2},3,{'metaglass':8},.1,ore=('oil',9))
    P={'copper':5,'lead':6}
    for b in ['graphite-press','multi-press','silicon-smelter','kiln','plastanium-compressor','phase-weaver','surge-smelter','cryofluid-mixer','pyratite-mixer']:
        x=P
        if b in('plastanium-compressor','phase-weaver','surge-smelter','multi-press'): x=add(P,{'silicon':opt.unl*30,'titanium':opt.unl*25+5,'metaglass':3})
        tech(b,b,CR[b],opt.lag+(5 if b in('phase-weaver','surge-smelter') else 0),x,.3 if x is not P else .1)
    if opt.crucible:
        h=1+min(1,.15*opt.heat); f={k:v*h*(h if v>0 else 1) for k,v in CR['silicon-crucible'].items()}
        tech('crucible','silicon-crucible',f,opt.lag,{'silicon':90,'titanium':80,'copper':20,'lead':20},1.0,integer=opt.int)
        T['crucible']['ore']=('heat',9*.75)
    tech('combustion','combustion-generator',{'coal':-.5,'power':1},opt.lag,P,.1)
    tech('steam','steam-generator',{'coal':-2/3,'water':-6,'power':5.5},opt.lag,add(P,{'metaglass':3}),.1)
    tech('thermal','thermal-generator',{'power':5.4},1,P,.1,ore=('heat',3))
    if opt.diff:
        tech('diff','differential-generator',{'pyratite':-3/11,'cryofluid':-6,'power':18},opt.lag,{'silicon':opt.dunl*30,'titanium':opt.dunl*25,'metaglass':4,'lead':6},.5,integer=opt.int)
    if opt.proj: tech('projector','overdrive-projector',{'phase-fabric':-.15},3,{'silicon':30,'titanium':25,'lead':6},.3,integer=opt.int,boost=False)
    if not opt.tech_plast_early: pass
    return T
def solve(opt,R,obj='slack'):
    """Feasible to release at R seconds?  Maximise worst slack multiple of final bills."""
    T=build(opt); dt=opt.dt
    F=R-24.7                       # T4 completion
    N=int(round((F+6.3)/dt)); dt=(F+6.3)/N
    items=['copper','lead','coal','sand','titanium','thorium','graphite','silicon','metaglass','pyratite','plastanium','phase-fabric','surge-alloy']
    flowonly=['water','oil','cryofluid','power']
    names=list(T); J=len(names)
    fixed=[collections.Counter() for _ in range(N)]; fwork=np.zeros(N)
    def pay(bill,t0,t1,work=0,m=1):
        for i in range(N):
            a,b=i*dt,(i+1)*dt; o=max(0,min(b,t1)-max(a,t0))/(t1-t0)
            if o:
                for k,v in bill.items(): fixed[i][k]+=o*v*m
                fwork[i]+=o*work
    B=lambda n:BL[n]['cost']
    poly=add(add(B('air-factory'),B('additive-reconstructor')),{'silicon':210,'lead':45,'graphite':120})
    pay(poly,F-62,F-52,2.2); 
    pay(add(B('overdrive-dome'),{'phase-fabric':10,'silicon':20}),F-34,F-28,3.5)
    harbor=add(add(B('naval-factory'),B('additive-reconstructor')),B('multiplicative-reconstructor'))
    harbor=add(harbor,{'silicon':16*30,'titanium':16*25+60,'lead':100,'copper':150})   # dock unloaders, belts
    pay(harbor,F-34,F-17,8)
    pay({'silicon':190,'metaglass':75,'graphite':40,'titanium':80},F-20,F)
    pay(B('exponential-reconstructor'),F-16.2,F,16.2)
    pay({'silicon':850,'titanium':750,'plastanium':650},F-1,F+6.3)
    pay(B('cryofluid-mixer'),F,F+6,.0,5)
    var=[]; 
    def nv(lo=0,hi=np.inf,c=0,i=0): var.append((lo,hi,c,i)); return len(var)-1
    A=[];lo=[];hi=[];tag=[]
    def con(d,l,h,t=None): A.append(d);lo.append(l);hi.append(h);tag.append(t)
    y=[[nv(i=int(T[n]['int'] and opt.int)) for t in range(N)] for n in names]        # builds
    base=[[nv() for t in range(N)] for n in names]     # activity machine-seconds/dt
    bo=[[nv(hi=np.inf if T[n]['boost'] and 'projector' in T else 0) for t in range(N)] for n in names]  # extra boosted activity
    sv={k:[nv() for t in range(N)] for k in items}
    mine={k:[nv(hi=6.67*opt.mine) for t in range(N)] for k in('copper','lead','coal')}
    slack=nv(hi=10,c=-1)   # scales final demand
    init={'copper':640,'lead':550,'metaglass':50,'graphite':35,'silicon':185}
    pj=names.index('projector') if 'projector' in names else None
    for t in range(N):
        now=t*dt
        d={k:{} for k in items+flowonly}
        work={}
        for j,n in enumerate(names):
            tc=T[n]
            for k,v in tc['cost'].items(): d[k][y[j][t]]=d[k].get(y[j][t],0)-v
            work[y[j][t]]=tc['work']
            for k,v in tc['flow'].items():
                if k in d:
                    d[k][base[j][t]]=d[k].get(base[j][t],0)+v*dt
                    d[k][bo[j][t]]=d[k].get(bo[j][t],0)+v*dt
            # capacity with lag (fractional)
            L=tc['lag']/dt; q=int(L); fr=L-q
            c={base[j][t]:1}
            # machines built in step s produce from s+1+L
            for s in range(0,t-q): 
                w=1 if s<t-q-1 else (1-fr)
                c[y[j][s]]=-w
            con(c,-np.inf,0)
            if tc['boost'] and pj is not None: con({bo[j][t]:1,base[j][t]:-1.25},-np.inf,0)
        if pj is not None:
            c={bo[j][t]:T[n]['area']/1.25 for j,n in enumerate(names)}; c[base[pj][t]]=-opt.cover
            con(c,-np.inf,0,('cover',t))
        for k in mine: d[k][mine[k][t]]=d[k].get(mine[k][t],0)+dt
        con({mine[k][t]:1 for k in mine},-np.inf,6.67*opt.mine)
        for k in items:
            c=dict(d[k]); c[sv[k][t]]=-1
            if t: c[sv[k][t-1]]=1
            dem=fixed[t][k]
            c[slack]=c.get(slack,0)-dem*1.0 if dem else 0
            r=-(init.get(k,0) if t==0 else 0)
            con(c,r,r,(k,t))
        for k in flowonly:
            con(d[k],0,np.inf,(k,t))
        con(work,-np.inf,max(0,opt.eta*dt-fwork[t]*opt.eta if fwork[t]<dt*.9 else .1),('build',t))
    for m in opt.maxn:
        n_,v_=m.split('='); con({y[names.index(n_)][t]:1 for t in range(N)},-np.inf,float(v_))
    for m in opt.notbefore:
        n_,v_=m.split('='); con({y[names.index(n_)][t]:1 for t in range(N) if t*dt<float(v_)},-np.inf,0)
    # deposits
    for o in ('copper','lead','coal','sand','titanium','thorium','oil','heat'):
        c={}
        for j,n in enumerate(names):
            if T[n]['ore'] and T[n]['ore'][0]==o:
                for t in range(N): c[y[j][t]]=T[n]['ore'][1]
        if c: con(c,-np.inf,DEP[o]*(opt.dep if o not in('oil','heat') else .8))
    # copper lane limit
    if opt.cucap:
        js=[j for j,n in enumerate(names) if T[n]['ore'] and T[n]['ore'][0]=='copper']
        for t in range(int(opt.cuuntil/dt)): con({base[j][t]:T[names[j]]['flow']['copper'] for j in js},-np.inf,opt.cucap)
    for (n_,t_),val in getattr(opt,'fix',{}).items():
        if n_ in names: i_=y[names.index(n_)][t_]; var[i_]=(val,val,0,0)
    r=[];c_=[];v=[]
    for i,a in enumerate(A):
        for k,x in a.items():
            if x: r.append(i);c_.append(k);v.append(x)
    M=sp.csr_matrix((v,(r,c_)),shape=(len(A),len(var)))
    integ=np.array([x[3] for x in var]) if opt.int else None
    cc=np.array([x[2] for x in var],float)
    if opt.int:
        res=milp(cc,constraints=LinearConstraint(M,lo,hi),bounds=Bounds([x[0] for x in var],[x[1] for x in var]),integrality=integ,options=dict(time_limit=opt.limit,mip_rel_gap=.01))
    else:
        from scipy.optimize import linprog
        lo_=np.array(lo,float);hi_=np.array(hi,float);eq=lo_==hi_
        up=~eq&np.isfinite(hi_);dn=~eq&np.isfinite(lo_)
        res=linprog(cc,A_ub=sp.vstack([M[up],-M[dn]]),b_ub=np.r_[hi_[up],-lo_[dn]],A_eq=M[eq],b_eq=hi_[eq],bounds=[(x[0],x[1]) for x in var],method='highs-ipm',options=dict(time_limit=opt.limit))
        if res.x is not None:
            du=np.zeros(len(A)); du[np.where(eq)[0]]=res.eqlin.marginals; res.dual=du
    if res.x is None: return 0,None
    info=dict(T=T,names=names,y=np.array([[res.x[i] for i in a] for a in y]),base=np.array([[res.x[i] for i in a] for a in base]),bo=np.array([[res.x[i] for i in a] for a in bo]),
        s={k:[res.x[i] for i in sv[k]] for k in items},dt=dt,F=F,tag=tag,dual=getattr(res,'dual',None),N=N)
    return res.x[slack],info
def parser():
    p=argparse.ArgumentParser(); a=p.add_argument
    a('--dt',type=float,default=10);a('--lag',type=float,default=12);a('--cov',type=float,default=.9);a('--eta',type=float,default=.6)
    a('--mine',type=float,default=.7);a('--unl',type=float,default=1);a('--dunl',type=float,default=.5);a('--heat',type=float,default=6.75)
    a('--crucible',type=int,default=1);a('--diff',type=int,default=1);a('--proj',type=int,default=1);a('--impulse',type=int,default=1)
    a('--dep',type=float,default=.8);a('--cover',type=float,default=120);a('--cucap',type=float,default=35);a('--cuuntil',type=float,default=280)
    a('--int',type=int,default=0);a('--limit',type=float,default=40);a('--tech_plast_early',type=int,default=1)
    a('--ints',nargs='*',default=[]);a('--maxn',nargs='*',default=[]);a('--notbefore',nargs='*',default=[]);a('--R',type=float,default=0);a('--show',type=int,default=0)
    return p
def best(opt,lo=240,hi=520,tol=2):
    while hi-lo>tol:
        m=(lo+hi)/2; s,_=solve(opt,m)
        if s>=1: hi=m
        else: lo=m
    return hi
def show(info,step=20):
    n=info['names'];dt=info['dt'];cum=info['y'].cumsum(1)
    print('cumulative builds'); ks=[j for j in range(len(n)) if cum[j,-1]>.05]
    ts=[int(x/dt) for x in np.arange(step,info['N']*dt,step)]
    print('%-14s'%'t',*['%5d'%(t*dt) for t in ts])
    for j in ks: print('%-14s'%n[j],*['%5.1f'%cum[j,min(t,info['N'])-1] for t in ts])
    print('gross/s')
    for k in ('copper','lead','graphite','silicon','titanium','thorium','metaglass','plastanium','phase-fabric','power','pyratite'):
        g=sum(max(0,info['T'][m]['flow'].get(k,0))*(info['base'][j]+info['bo'][j]) for j,m in enumerate(n))
        print('%-14s'%k,*['%5.1f'%g[min(t,info['N'])-1] for t in ts])
if __name__=='__main__':
    o=parser().parse_args()
    if o.R: s,i=solve(o,o.R); print('slack',round(s,3)); 
    else: b=best(o); print('best R',round(b,1)); s,i=solve(o,b)
    if o.show: show(i)

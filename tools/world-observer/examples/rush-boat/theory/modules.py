"""Module table for modsim from a route table. F holds measured core flows per second for known modules;
other modules get flows from their blocks. Drill flows follow the belts, power follows the wires."""
from common import *
TH=6.3
K=dict(cu=.0923*.98,pb=.0923*.82,co=.0857*1.11,sa=.1)
# id: list of (flows, power, projector group)
def m(o,t): return ({'cu':'copper','pb':'lead','co':'coal','sa':'sand'}[o],K[o]*t)
F={
's010-084':[],
'slag':[({'copper':.71,'lead':.43,'graphite':.29,'titanium':.29},1.1,0)],
's000-000':[(dict([m('cu',160)]),0,0)],'s001-000':[(dict([m('cu',140)]),0,0)],'s002-012':[(dict([m('cu',16)]),0,0)],'last-copper':[(dict([m('cu',4)]),0,0)],
's006-048':[],'s005-036':[({'silicon':1.24},0,0)],'s004-036':[({'silicon':1.2},0,0)],'smelter-ne':[({'silicon':1.2},0,0)],
'seed-titanium':[({'titanium':3.4},0,0)],'finish-titanium':[({'titanium':5.66},0,0)],'ti-south-a':[({'titanium':1.6},0,0)],'ti-south':[({'titanium':4.6},0,0)],'west-expansion':[({'titanium':1.13},0,0)],
's007-048':[({'graphite':.7},0,0)],'s008-060':[({'graphite':1.33},0,0)],'s009-072':[(dict([m('pb',28)]),0,3)],'west-graphite':[({'graphite':1.9},0,0)],
'user-press2':[({'graphite':1.33},0,0)],'user-press7':[({'graphite':2.67},0,0)],'user-press12':[({'graphite':2.67},0,0)],
'lead-lane':[(dict([m('pb',20)]),0,0)],'lead-low':[(dict([m('pb',20)]),0,0)],'s012-096':[(dict([m('pb',24)]),0,3)],'s013-108':[(dict([m('pb',52)]),0,3)],
'core-sand':[(dict([m('sa',48)]),0,0)],'core-sand2':[(dict([m('sa',48)]),0,0)],'core-sand3':[(dict([m('sa',48)]),0,0)],'core-sand4':[(dict([m('sa',44)]),0,0)],
'kiln-feed':[({'metaglass':4.0},-5.5,0),({'lead':-2.1},0,0)],'core-coal2':[(dict([m('co',48)]),0,0)],'core-coal':[(dict([m('co',56)]),0,0)],
'multi-press':[({'coal':-6,'graphite':4},1.8,0)],'press-kit':[({'titanium':-2,'plastanium':1},3,0)],
's022-192':[({},-TH,1)],'boost-grid':[({},-2*TH,1)],'s027-216':[({},-TH,1)],'buffer-grid':[({},-TH,1)],'s039-276':[({},-3*TH,1)],'late-pair':[({},-2*TH,1)],
's067-504':[({},-TH,1)],'s046-336':[({},-2*TH,1)],'s049-360':[({},-2*TH,1)],'s047-348':[({},-2*TH,1)],'s068-516':[({},-TH,1)],'therm-b':[({},-4*TH,1)],'support':[({},-TH,1)],'s045-324':[({},-2*TH,1)],
's024-204':[({},-12,0)],
'crucible':[({'coal':-5.7,'sand':-9.6,'lead':-1.5,'silicon':21.3},4.5,1)],
'core-kilns':[({'lead':-4,'sand':-4,'metaglass':4},1.2,0)],'kilns3':[({'lead':-4,'metaglass':4},1.2,0)],
'laser-1':[({'thorium':5.4},2.2,0)],'s014-120':[({'thorium':2.7},1.1,0)],'s034-252':[({'thorium':2.7},1.1,0)],
's021-192':[({'lead':7.4},3,2)],'s025-216':[({'lead':7.4},3,3)],'blast-lead2':[({'lead':7.4},3,3)],
's036-264':[({'thorium':4.9},3,2)],'thorium-west':[({'thorium':4.9},3,2)],'thorium-3':[({'thorium':4.9},3,1)],
's038-264':[({'sand':8.8},3,2)],'s041-300':[({'sand':8.8},3,2)],
'press-row':[({'titanium':-4,'plastanium':2},6,2),({'titanium':5.7},3,2)],'press-b':[({'titanium':-4,'plastanium':2},6,2)],
'weaver-1':[({'thorium':-2,'sand':-5,'phase-fabric':.5},5,2)],'s040-288':[({'thorium':-2,'sand':-5,'phase-fabric':.5},5,2)],'weaver-3':[({'thorium':-6,'sand':-15,'phase-fabric':1.5},15,2)],
's044-324':[({'thorium':-2,'sand':-5,'phase-fabric':.5},5,2),({'sand':8.8},3,2)],
'surge1':[({'copper':-2.4,'lead':-3.2,'silicon':-2.4,'titanium':-1.6,'surge-alloy':.8},4,1)],'surge2':[({'copper':-2.4,'lead':-3.2,'silicon':-2.4,'titanium':-1.6,'surge-alloy':.8},4,0)],
'ti-nw-blast':[({'titanium':11.4},6,1)],'ti-blast':[({'titanium':5.7},3,2)],'titanium-north':[({'titanium':3.5},0,0)],
'coal-blast':[({'coal':6.5},3,0)],'lead-belt2':[({'lead':14},6,2)],'lead-top':[({'lead':14},6,2)],
'thorium-n1':[({'thorium':4.9},3,2)],'thorium-n2':[({'thorium':4.9},3,2)],'multi-press2':[({'coal':-6,'graphite':4},1.8,0)],
'weaver-ne':[({'thorium':-4,'sand':-10,'phase-fabric':1},10,0)],
'differential':[({'coal':-1.5,'lead':-3,'sand':-3,'titanium':-1},-72,0)],
}
MS={'silicon-projector':'P4','mono-poly':'poly','southeast-dome':'dome','southeast-t4':'T4','s043-312':'P1','weave-boost':'P2','boost-lead':'P3'}
REF={'s050-360':dict(copper=560,lead=80,graphite=0),'s048-360':dict(copper=130),'recover-thermal':{},'smelter-ne-off':dict(copper=30,lead=20),'press2-off':dict(titanium=50,lead=50),'recover-east':dict(copper=20)}
FIX={'s051-372':2.0,'s061-444':1.0,'pump-oil':0,'southeast-t4':0}
NEED={'s005-036':['s006-048'],'s004-036':['s006-048'],'s023-204':['east-smelters'],'s028-216':['west-smelters'],'s029-228':['s028-216'],'s032-240':['west-smelters'],'s031-228':['s029-228','s032-240'],'s033-252':['s031-228'],'s035-252':['s033-252'],'user-press7':['user-press2'],'user-press12':['user-press7'],'core-kilns':[],'s028':[]}
KILL={'s050-360':['s005-036','s006-048'],'smelter-ne-off':['smelter-ne'],'stop-surge':['surge1','surge2'],'lead-belt2-end':['lead-belt2','lead-top'],'stop-slag':['slag']}
NOBILL={'southeast-dome':0}
NM=dict(cu='copper',pb='lead',co='coal',sa='sand',ti='titanium',th='thorium')
RATE=dict(cu=60/650,pb=60/650,co=60/700,sa=.1)
SMELT={'east-smelters':3.9,'s023-204':1.0,'west-smelters':6.0,'s028-216':1.5,'s029-228':1.5,'s032-240':2.5,'s031-228':7.5,'s033-252':3.0,'s035-252':3.0,}
TILE={('pb','b'):.4625,('th','b'):.306,('sa','b'):.55,('ti','b'):.357,('co','b'):.4,('th','l'):.3,('ti','p'):.27,('sa','m'):.1,('pb','m'):60/650,('cu','m'):60/650,('co','m'):60/700,('co','p'):.12,('sa','p'):.15,('cu','p'):.13,('pb','p'):.13}
_ref=None
def comp(k): return sorted(' '.join(q[:3]) for q in k if q[-1]!='-1' and not any(w in q[0] for w in('conveyor','node','conduit')))
def eff_of(i,k):
    """hand-measured flows where the module is the measured one, otherwise flows from its blocks"""
    global _ref
    if _ref is None:
        _ref={}
        for f in ('crucible-eight-press','crucible'):
            for h,kk in R(f).st: _ref[h[0]]=comp(kk)
    b=i.split('~')[0]
    if b in F and (b not in _ref or _ref[b]==comp(k) or b in('s009-072','seed-titanium','s010-084')): return F[b]
    c=lambda w: sum(1 for q in k if q[0]==w and q[-1]!='-1'); E_=[]
    ti={}; dp=0
    for q in k:
        if q[0].endswith('drill') and q[-1]!='-1':
            o,a=ore(q[0],int(q[1]),int(q[2]))
            if o in NM and not(o in('co','sa') and (c('silicon-smelter') or c('graphite-press') or c('kiln') or b in SMELT)): ti[NM[o]]=ti.get(NM[o],0)+a*TILE.get((o,q[0][0]),0)
            dp+=dict(b=3,l=1.1).get(q[0][0],0)
    if ti: E_.append((ti,dp,0))
    elif dp: E_.append(({},dp,0))
    gen=TH*c('thermal-generator')
    if gen: E_.append(({},-gen,1))
    if c('combustion-generator')+c('steam-generator'): E_.append(({},-c('combustion-generator')-5.5*c('steam-generator'),0))
    for w,f,p in (('plastanium-compressor',{'titanium':-2,'plastanium':1},3),('phase-weaver',{'thorium':-2,'sand':-5,'phase-fabric':.5},5),('surge-smelter',{'copper':-2.4,'lead':-3.2,'silicon':-2.4,'titanium':-1.6,'surge-alloy':.8},4),('multi-press',{'coal':-6,'graphite':4},1.8)):
        if c(w): E_.append(({a:v*c(w) for a,v in f.items()},p*c(w),0))
    if c('kiln') and i!='s010-084': E_.append(({'lead':-2*c('kiln'),'metaglass':2*c('kiln')},.6*c('kiln'),0))
    if b in SMELT: E_.append(({'silicon':SMELT[b]},.5*c('silicon-smelter'),0))
    return E_
def drl(n):
    import belts,boost; from collections import defaultdict
    B=boost.boosters(R(n).st)
    belts.MASK=lambda q:boost.mask(q,B)
    G=defaultdict(float); tot=defaultdict(float)
    ST=R(n).st; EF={h[0]:eff_of(h[0],k) for h,k in ST}
    for m_,q,o,a,al in belts.trace(ST):
        if any(NM.get(o) in f and f[NM[o]]>0 for f,p,g in EF[m_]) and al:
            G[m_,o,boost.mask(q,B),tuple('%s/%s/%s/%s'%(','.join(sorted(s)),k,c,','.join(sorted(u))) for s,k,c,u in al)]+=a; tot[m_,o]+=a
    return G,tot
def build(n):
    import boost
    L=[];ids=[]; G,tot=drl(n); BB=boost.boosters(R(n).st)
    for h,k in R(n).st:
        w,c=bill(k); i=h[0]; ids.append(i)
        mine=1 if h[1]=='build' and h[4]=='copper' else 2 if h[1]=='build' and h[4]=='lead' else 0
        s=f'mod {i} {w:.3f} {len(k)} {mine} '+' '.join(f'{a}={v:.0f}' for a,v in c.items() if a in('copper','lead','coal','sand','titanium','thorium','graphite','silicon','metaglass','plastanium','phase-fabric','surge-alloy'))
        for q in k:
            if q[0]=='overdrive-projector' and q[-1]!='-1': s+=' ms=P%d'%{1:1,2:2,4:3,16:4}[boost.GP[int(q[1]),int(q[2])]]
        if i in('mono-poly','southeast-dome','southeast-t4'): s+=' ms='+MS[i]
        for a,v in REF.get(i,{}).items(): s+=f' +{a}={v}'
        if len(h)>3 and h[2]!='-': s+=f' px={h[2]} py={h[3]}'
        if i in FIX: s+=f' fixed={FIX[i]}'
        s+=''.join(' kill='+x for x in KILL.get(i,()))
        L.append(s)
        ng=sum(q[0]=='graphite-press' and q[-1]!='-1' for q in k)
        ef=[(f,p,g) for f,p,g in eff_of(i,k) if set(f)!={'graphite'}]+([({'graphite':.667*ng},0,0)] if ng else [])
        ef2=[]
        for f,p,g in ef:
            f=dict(f)
            for o in list(NM):
                it=NM[o]
                if f.get(it,0)>0 and (i,o) in tot:
                    r=RATE[o] if o in RATE and p==0 else f[it]/tot[i,o]
                    for (m_,oo,g_,al),a in G.items():
                        if m_==i and oo==o: L.append(f'drl {i} {it} {r*a:.3f} {int(p>0)} {g_} '+' '.join(al))
                    del f[it]
            ef2.append((f,p,g))
        for f,p,g in ef2: L.append(f'eff {i} pw={p} grp={16 if i in SMELT and 'silicon' in f else boost.modmask(k,BB)} '+' '.join(f'{a}={v:.3f}' for a,v in f.items())+''.join(' need='+x for x in NEED.get(i,()) if 'silicon' in f or 'graphite' in f))
        if i=='southeast-t4': break
    import grid; V,E_,A_=grid.grid(R(n).st)
    for v in V: L.append(f'pv {v[0]} {v[1]} {v[2]} {v[3]} {v[4]:.1f} {v[5]} {v[6]}')
    for a,b in sorted(E_): L.append(f'pe {a} {b}')
    for a,b in sorted(A_): L.append(f'pa {a} {b}')
    return L,ids
def write(n,extra=()):
    os.makedirs(WORK,exist_ok=True); L,ids=build(n); open(f'{WORK}/{n}.mod','w').write('\n'.join(list(extra)+L)+'\n'); open(f'{WORK}/{n}.ord','w').write('\n'.join(ids)+'\n')

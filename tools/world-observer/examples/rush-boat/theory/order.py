"""Order rules of a module set with dependencies derived from the tiles they touch"""
from modules import *
import math
TR=('conveyor','router','junction','gate','sorter','unloader','pump','conduit','distributor')
def tr(b): return any(t in b for t in TR)
def cells(q):
    n=SZ.get(q[0],1); o=(n-1)//2; x,y=int(q[1]),int(q[2]); return [(x-o+i,y-o+j) for i in range(n) for j in range(n)]
def deps(r):
    occ={}; D={}
    for h,k in r.st:
        d=set(); mine={}
        for q in k:
            clr=h[1]=='clear' or (len(q)>3 and q[3]=='-1')
            for c in cells(q):
                if c in occ and occ[c][0]!=h[0]: d.add(occ[c][0])
                if clr: continue
                for a in ((1,0),(-1,0),(0,1),(0,-1)):
                    z=occ.get((c[0]+a[0],c[1]+a[1]))
                    if z and z[0]!=h[0] and (tr(q[0]) or tr(z[1])) and not (tr(q[0]) and 'drill' in z[1]) : d.add(z[0])
                    if z and z[0]!=h[0] and tr(q[0]) and 'drill' in z[1] and False: d.add(z[0])
            if q[0].startswith('power-node') and len(q)>4:
                for l in q[4].split(';'):
                    if ',' in l:
                        z=occ.get(tuple(map(int,l.split(','))))
                        if z and z[0]!=h[0]: d.add(z[0])
            for c in cells(q): mine[c]=(h[0],q[0]) if not clr else (h[0],'gone')
        occ.update(mine); D[h[0]]=d
    return D
KEEP=set('''s000-000 s001-000 s002-012 s003-024 recover-thermal mono-poly s050-360 s051-372 s052-384 s054-396 stop-alloy-feed southeast-dome s061-444 s055-408 retire-mono s058-420 s057-420 dock-parallel-feeds southeast-t4 s059-432 stop-surge pump-oil'''.split())
XD={'recover-east':['s020-180','s022-192'],'recover-north':['east-smelters','s022-192'],'s004-036':['s006-048'],'s000-000':['recover-thermal'],'s050-360':['mono-poly'],'s061-444':['southeast-dome','weave-boost'],'north-pumps':['s024-204'],'core-kilns':['smelter-ne-off'] if 1 else [],'lead-belt2-end':['lead-top'],'stop-alloy-feed':['southeast-dome'],'stop-surge':['southeast-dome'],'s024-204':['s020-180','laser-1'],'lead-top':['lead-belt2'],'s048-360':['press-kit','ti-south'],'s001-000':['s000-000'],'crucible':['press-kit','s022-192','core-coal2','kiln-feed'],'weaver-1':['s036-264','s038-264'],'southeast-dome':['surge2'],'kiln-feed':['s010-084'],'press-row':['kiln-feed'],'core-coal':[],'laser-1':['kiln-feed'],'s055-408':['southeast-dome'],'press-b':['press-row'],'user-press7':['user-press2'],'user-press12':['user-press7'],'retire-mono':['mono-poly','southeast-dome']}
def make(r,name,drop=()):
    alloy_after_dome(r)
    r.save(name); L,ids=build(name); D=deps(r); out=[]
    for l in L:
        f=l.split()
        if f[0]=='mod':
            i=f[1]; d=set(D.get(i,()))|set(XD.get(i,[])); d.discard(i)
            if i=='southeast-t4': d|=KEEP-{i}
            d={x for x in d if x in ids}
            l+=''.join(' dep='+x for x in sorted(d))+('' if i in KEEP else ' opt')
        out.append(l)
    open(f'{WORK}/{name}.mod','w').write('\n'.join(out)+'\n'); open(f'{WORK}/{name}.ord','w').write('\n'.join(ids)+'\n'); return D
def alloy_after_dome(r):
    """the dome needs 120 surge alloy; cutting the alloy feed first leaves it unfinished for ever"""
    for s in ('stop-alloy-feed','stop-surge'):
        I=[h[0] for h,k in r.st]
        if s in I and I.index(s)<I.index('southeast-dome'):
            x=r.st.pop(I.index(s)); r.st.insert(I.index('southeast-dome'),x)
    return r
def reach(r,lim=25.9):
    """pull approach points towards the farthest tile: the unit may stop about a tile short on any side"""
    for h,k in r.st:
        if len(h)<4 or h[2]=='-' or not k: continue
        x,y=float(h[2]),float(h[3]); P=[(int(q[1])+(SZ.get(q[0],1)%2==0)*.5,int(q[2])+(SZ.get(q[0],1)%2==0)*.5) for q in k]
        for _ in range(60):
            fx,fy=max(P,key=lambda p:math.hypot(p[0]-x,p[1]-y)); d=math.hypot(fx-x,fy-y)
            if d<=lim: break
            x+=(fx-x)/d*.25; y+=(fy-y)/d*.25
        h[2],h[3]='%g'%round(x,1),'%g'%round(y,1)
    return r
def emit(r,order,name):
    reach(r)
    pos={x:i for i,x in enumerate(order)}; k=next(i for i,z in enumerate(r.st) if z[0][0]=='southeast-t4')
    head=sorted([z for z in r.st[:k+1] if z[0][0] in pos],key=lambda z:pos[z[0][0]]); r.st[:]=head+r.st[k+1:]; return r

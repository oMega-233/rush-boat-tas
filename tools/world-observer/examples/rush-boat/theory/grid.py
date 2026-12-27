"""electric grid of a route: every powered building, its laser links and touching neighbours"""
from boost import *
USE={'multi-press':1.8,'silicon-smelter':.5,'silicon-crucible':4,'kiln':.6,'plastanium-compressor':3,'phase-weaver':5,'surge-smelter':4,'pyratite-mixer':.2,'separator':1.1,'spore-press':.7,'overdrive-projector':3.5,'overdrive-dome':10,'rotary-pump':.3,'impulse-pump':1.3,'laser-drill':1.1,'blast-drill':3,'cryofluid-mixer':1,'cultivator':1.333,'air-factory':1.2,'additive-reconstructor':3,'multiplicative-reconstructor':6}
GEN={'combustion-generator':1,'steam-generator':5.5,'differential-generator':18,'thermal-generator':6.3}; CAPB={'battery':4000/60,'battery-large':50000/60}
def grid(st):
    B=boosters(st); V=[]; at={}; pend=[]; E=set()
    for h,k in st:
        for q in k:
            key=(int(q[1]),int(q[2]))
            if q[-1]=='-1' or h[1]=='clear':
                for i,v in enumerate(V):
                    if v[7]==key and v[1]=='-' : v[1]=h[0]
                continue
            b=q[0]; node=b.startswith('power-node')
            if not(node or b in USE or b in GEN or b in CAPB): continue
            i=len(V); V.append([h[0],'-',GEN.get(b,0),USE.get(b,0),CAPB.get(b,0),mask(q,B),int(b in USE and not b.endswith('drill') and not b.startswith('over')),key,b,set(cells(q))])
            if node:
                for l in ' '.join(q[4:]).replace(' ',';').split(';'):
                    if ',' in l: pend.append((i,tuple(map(int,l.split(',')))))
        if h[0]=='southeast-t4': break
    for i,p in pend:
        for j,v in enumerate(V):
            if v[7]==p and j!=i: E.add((min(i,j),max(i,j)))
    own=defaultdict(list)
    for i,v in enumerate(V):
        for c in v[9]: own[c].append(i)
    for i,v in enumerate(V):
        for x,y,_ in rim(v[9]):
            for j in own.get((x,y),()):
                if j!=i and not (v[3] and V[j][3] and not v[4] and not V[j][4]): E.add((min(i,j),max(i,j)))
    A=set()
    for i,v in enumerate(V):
        if v[8].startswith('power-node'):
            s=2 if 'large' in v[8] else 1; R_=15 if s==2 else 6; nx,ny=v[7][0]+(s==2)*.5,v[7][1]+(s==2)*.5
            for j,w in enumerate(V):
                if w[8].startswith('power-node'): continue
                z=SZ.get(w[8],1); cx,cy=w[7][0]+(z%2==0)*.5,w[7][1]+(z%2==0)*.5
                if math.hypot(max(0,abs(cx-nx)-z/2),max(0,abs(cy-ny)-z/2))<=R_ and (min(i,j),max(i,j)) not in E and (v[0]!=w[0] or i<j): A.add((j,i))
    return V,E,A
if __name__=='__main__':
    V,E,A=grid(R(sys.argv[1]).st); p=list(range(len(V)))
    def f(i):
        while p[i]!=i: i=p[i]
        return i
    for i,j in list(E)+[(b,n) for b,n in A if n<b]: p[f(i)]=f(j)
    C=defaultdict(list)
    for i,v in enumerate(V): C[f(i)].append(v)
    for c in C.values(): print(len(c),'gen',sum(v[2] for v in c),'use',round(sum(v[3] for v in c),1),sorted({v[0] for v in c})[:12], [v[8]+str(v[7]) for v in c][:3])

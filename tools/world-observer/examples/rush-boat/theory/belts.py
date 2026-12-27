"""trace every drill of a route along its conveyors to the core: which modules must exist, which belt end it shares"""
from common import *
from collections import deque,defaultdict
D4=((1,0),(0,1),(-1,0),(0,-1)); CORES=[(28,28),(28,64),(64,64),(64,28)]
def core(x,y): return any(abs(x-a)<=2 and abs(y-b)<=2 for a,b in CORES)
CAP={'conveyor':5.0,'titanium-conveyor':11.0,'distributor':7.5}
def cells(q):
    n=SZ.get(q[0],1); o=(n-1)//2; x,y=int(q[1]),int(q[2]); return [(x-o+i,y-o+j) for i in range(n) for j in range(n)]
def rim(cs):
    c=set(cs); return {(x+a,y+b,i) for x,y in cs for i,(a,b) in enumerate(D4) if (x+a,y+b) not in c}
MASK=lambda q:0
def cw(caps): return '+'.join('%g:%d'%c for c in sorted(caps)) or '99:0'
def trace(st):
    """yield (module, drill, ore, tiles, [(needs, sink, cap, until)]); each belt tile is followed in its first and in its last version"""
    occ={}; drills=[]; gone={}
    for h,k in st:
        for q in k:
            if q[-1]=='-1':
                if q[0].endswith('drill'): gone[q[1],q[2]]=h[0]; continue
                for c in cells(q): occ.setdefault(c,[]).append((h[0],None))
                continue
            if q[0].endswith('drill'): drills.append((h[0],q)); continue
            for c in cells(q): occ.setdefault(c,[]).append((h[0],q))
        if h[0]=='southeast-t4': break
    def kind(q): return (q[0].replace('titanium-',''),q[3] if len(q)>3 else '0')
    def step(c,d,q):
        b=q[0]
        if b in('conveyor','titanium-conveyor'):
            r=int(q[3]) if len(q)>3 else 0
            return None if d==(r+2)%4 else [((c[0]+D4[r][0],c[1]+D4[r][1]),r)]
        if b=='junction': return [((c[0]+D4[d][0],c[1]+D4[d][1]),d)]
        if b.startswith('bridge') or b.startswith('phase-conv'):
            l=q[4] if len(q)>4 else ''
            if ',' in l: return [(tuple(map(int,l.split(';')[0].split(','))),d)]
            return [((c[0]+D4[d][0],c[1]+D4[d][1]),d)]
        if any(w in b for w in ('router','sorter','gate','distributor')): return [((x,y),i) for x,y,i in rim(cells(q)) if i!=(d+2)%4 or b=='distributor']
        return None
    def follow(q,m,ver):
        alts=set()
        for x,y,d in rim(cells(q)):
            if core(x,y): alts.add((frozenset(),'core','99:0',frozenset())); continue
            seen={(x,y)}; Q=deque([((x,y),d,frozenset(),frozenset(),frozenset())]); done=False
            while Q and not done:
                c,d1,need,cap,unt=Q.popleft(); L=[e for e in occ.get(c,[]) if e[1]]
                if not L: continue
                e=L[0] if ver==0 else L[-1]; nx=step(c,d1,e[1])
                if not nx: continue
                i=occ[c].index(e); u=unt|{z[0] for z in occ[c][i+1:] if z[1] is None or kind(z[1])!=kind(e[1])}
                w=cap|({(CAP[e[1][0]],MASK(e[1]))} if e[1][0] in CAP else set()); nn=need if e[0]==m else need|{e[0]}
                for z,dd in nx:
                    if core(*z): alts.add((nn,'%d,%d'%c,cw(w),u)); done=True; break
                    if z not in seen: seen.add(z); Q.append((z,dd,nn,w,u))
        return alts
    for m,q in drills:
        o,a=ore(q[0],int(q[1]),int(q[2]))
        g=gone.get((q[1],q[2])); X={(n,s,w,u|{g}) if g and g!=m else (n,s,w,u) for n,s,w,u in follow(q,m,0)|follow(q,m,1)}
        yield m,q,o,a,sorted(X,key=lambda v:(sorted(v[0]),v[1:3],sorted(v[3])))
if __name__=='__main__':
    n=sys.argv[1]; T=defaultdict(float); bad=defaultdict(float)
    for m,q,o,a,al in trace(R(n).st):
        if al: T[(m,o,q[0],tuple((','.join(sorted(s)),k,c,','.join(sorted(u))) for s,k,c,u in al))]+=a
        else: bad[m,q[0][:5],o]+=a
    for k,v in T.items(): print(k[0],k[1],k[2][:5],v,k[3])
    print('NO PATH',dict(bad))

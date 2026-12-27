"""Route tables, map ore, block costs and replay access shared by the module-order model."""
import collections,os,re,subprocess,sys
from pathlib import Path
HERE=os.path.dirname(os.path.abspath(__file__))
REPO=os.path.abspath(HERE+'/../../../../..')
WORK=os.environ.get('THEORY_WORK',REPO+'/tmp/world-observer/rush-boat-theory')
sys.path.insert(0,HERE)
SZ={'mechanical-drill':2,'pneumatic-drill':2,'laser-drill':3,'blast-drill':4,'graphite-press':2,'silicon-smelter':2,'steam-generator':2,'thermal-generator':2,'plastanium-compressor':2,'phase-weaver':2,'overdrive-projector':2,'kiln':2,'multi-press':3,'silicon-crucible':3,'differential-generator':3,'container':2,'vault':3,'pyratite-mixer':2,'cryofluid-mixer':2,'surge-smelter':3,'overdrive-dome':3,'separator':2,'battery-large':3,'power-node-large':2,'impulse-pump':3,'rotary-pump':2,'air-factory':3,'naval-factory':3,'additive-reconstructor':3,'distributor':2,'multiplicative-reconstructor':5,'exponential-reconstructor':7}
def find(n):
    """a table by path, by name in routes/, or by name in the work directory"""
    n=str(n); b=n[:-4] if n.endswith('.txt') else n
    for p in (n,f'{WORK}/{b}.txt',f'{HERE}/routes/{b}.txt'):
        if os.path.isfile(p): return p
    raise FileNotFoundError(n)
def replay(n,seed=11): return f'{WORK}/r_{n}_{seed}'
def finishes(n,seed=11):
    """real finish second of every step; from a replay, else from the packed calibration set"""
    p=replay(n,seed)+'/events.tsv'; out={}
    if os.path.exists(p):
        for l in open(p):
            f=l.split('\t')
            if f[0]=='finish': out[f[2]]=int(f[1])/60
    elif os.path.exists(f'{WORK}/{n}.real'):
        for l in open(f'{WORK}/{n}.real'): a,b=l.split(); out[a]=float(b)
    return out
class R:
    def __init__(s,path=None):
        s.st=[]
        for l in Path(find(path or 'record')).read_text().splitlines():
            l=l.split('#')[0].split()
            if not l: continue
            if l[0]=='@': s.st.append([l[1:],[]])
            else: s.st[-1][1].append(l)
    def i(s,id): return next(k for k,x in enumerate(s.st) if x[0][0]==id)
    def rows(s,id): return s.st[s.i(id)][1]
    def move(s,id,before):
        x=s.st.pop(s.i(id)); s.st.insert(s.i(before),x); return s
    def drop(s,id): s.st.pop(s.i(id)); return s
    def at(s,id,x,y): s.st[s.i(id)][0][2:4]=[str(x),str(y)]; return s
    def ins(s,before,id,x,y,rows,action='build',mine='copper'):
        rows=[r.split() if isinstance(r,str) else [str(a) for a in r] for r in rows]
        s.st.insert(s.i(before) if before else len(s.st),[[id,action,str(x),str(y),mine if action=='build' else '-'],rows]); return s
    def take(s,id,pred):
        """remove matching rows from a step and return them"""
        k=s.rows(id); t=[r for r in k if pred(r)]; k[:]=[r for r in k if not pred(r)]
        if not k: s.drop(id)
        return t
    def without(s,pred):
        for h,k in s.st:
            if h[1] in('build',): k[:]=[r for r in k if not pred(r)]
        s.st=[x for x in s.st if x[1]]; return s
    def save(s,name):
        os.makedirs(WORK,exist_ok=True); p=f'{WORK}/{name}.txt'
        Path(p).write_text('\n'.join('@ '+' '.join(h)+'\n'+'\n'.join(' '.join(r) for r in k) for h,k in s.st)+'\n'); return p
T={}
for l in open(HERE+'/terrain.tsv'):
    f=l.rstrip('\n').split('\t')
    if f[0].lstrip('-').isdigit(): T[int(f[0]),int(f[1])]=' '.join(f[2:])
def ore(b,x,y):
    n=SZ[b];o=(n-1)//2;c=collections.Counter()
    for i in range(n):
        for j in range(n):
            t=T.get((x-o+i,y-o+j),'')
            c['ti' if 'titanium' in t else 'th' if 'thorium' in t else 'co' if 'ore-coal' in t else 'cu' if 'copper' in t else 'pb' if 'lead' in t else 'sa' if 'sand' in t else '-']+=1
    c.pop('-',None); return c.most_common(1)[0] if c else ('sa',0)
COST={}
for l in open(HERE+'/costs.tsv'):
    f=l.rstrip('\n').split('\t')
    if f[0]=='block': COST[f[1]]=(float(f[2]),dict((a.split('=')[0],float(a.split('=')[1])) for a in f[6].split(',')) if len(f)>6 and '=' in f[6] else {})
MISS=collections.Counter()
def bill(k):
    c=collections.Counter(); w=0
    for q in k:
        if len(q)>3 and q[3]=='-1': continue
        if q[0] not in COST: MISS[q[0]]+=1; continue
        t,b=COST[q[0]]; w+=t
        for a,v in b.items(): c[a]+=v
    return w,c

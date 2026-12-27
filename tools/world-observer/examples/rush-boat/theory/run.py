"""Front end of the module-order model.
run.py build                      compile the solver and the replay classes
run.py check                      model against the replays of the packed calibration set
run.py replay TABLE.. [seed=11] [ships=1] [until=400]   official-runtime replay
run.py compare TABLE              step-by-step model error against its replay
run.py solve TABLE [sec=30] [temp=4] [seeds=4]          optimise the order, write and replay the best tables
run.py fit [sec=40]               refit params.txt on the calibration set and every solved table"""
from order import *
import copy,shutil,tarfile
from pathlib import Path
from tempfile import TemporaryDirectory
from concurrent.futures import ThreadPoolExecutor as Pool
EXE=WORK+'/modsim'; PAR=HERE+'/params.txt'; CLS=WORK+'/classes'
NATIVE=os.path.abspath(HERE+'/../native'); SAVE=REPO+'/tmp/world-observer/rush-boat-practice/fish-rushboat.msav'
CP=':'.join([CLS,CLS+'/mod.jar',REPO+'/dependencies/mindustry-runtime/160.8/server-release.jar',REPO+'/tmp/mlog-simulator/game-runtime/classes'])
ENV={**os.environ,'PARAMS':PAR}
HOLD='n4 n1 l_a m3 c_a c_b d_c d_d b_e x3 vw1 vp0 g1d g2d h1d h2d'.split()
def unpack():
    os.makedirs(WORK,exist_ok=True)
    with tarfile.open(HERE+'/calibration.tar.xz') as t:
        names=sorted({m.name.rsplit('.',1)[0] for m in t.getmembers()})
        for m in t.getmembers():
            if not os.path.exists(f'{WORK}/{m.name}'): t.extract(m,WORK,filter='data')
    return names
def build_all():
    os.makedirs(CLS,exist_ok=True)
    subprocess.run(['g++','-O3','-march=native','-o',EXE,HERE+'/modsim.cpp'],check=True)
    subprocess.run([sys.executable,REPO+'/tools/world-observer/build.py','--output',CLS+'/mod.jar'],check=True)
    subprocess.run(['javac','-cp',CP,'-d',CLS]+[f'{NATIVE}/{f}' for f in sorted(os.listdir(NATIVE)) if f.endswith('.java')],check=True)
def pack_tables(tables):
    """Pack each distinct construction table once. Seeds and haul policies use fresh JVMs."""
    os.makedirs(WORK, exist_ok=True)
    tables = {name: Path(find(name)) for name in tables}
    with TemporaryDirectory(dir=WORK) as tmp:
        outputs = {}
        sources = {}
        pairs = []
        for name, path in tables.items():
            data = path.read_bytes()
            if data not in outputs:
                outputs[data] = Path(tmp) / f'{len(outputs)}.json'
                pairs.extend([path, outputs[data]])
            sources[name] = outputs[data]
        if pairs:
            subprocess.run(['java', '-Xmx400m', '-cp', CP, 'worldobserver.RouteTable',
                            tmp + '/world', SAVE, 'pack', *pairs], check=True)
        return {name: path.read_bytes() for name, path in sources.items()}


def replay_one(n,seed=11,ships=1,until=400,*,packed=None,flow=False,efficiency=False):
    """same flags as the recorded route; the feed and gate flags only act on the crucible routes"""
    if flow and efficiency:
        raise ValueError('Choose one diagnostic listener')
    b = os.path.basename(n).removesuffix('.txt')
    w = replay('efficiency-' + b if efficiency else b, seed)
    os.makedirs(w, exist_ok=True)
    for f in os.listdir(w):
        if f.endswith('.tsv'): os.remove(f'{w}/{f}')
    if packed is None:
        packed = pack_tables([n])[n]
    Path(w, 'route.json').write_bytes(packed)
    main = 'worldobserver.FlowAudit' if flow else 'worldobserver.FishSync'
    if efficiency:
        main = 'worldobserver.EfficiencyAudit'
    c=['java','-Xms96m','-Xmx480m','-XX:ActiveProcessorCount=2','-XX:+UseSerialGC','-XX:+UnlockExperimentalVMOptions','-XX:hashCode=2',f'-Dfish.seed={seed}','-cp',CP,main,SAVE,'route.json','world',str(until),'28,28','--local-player','--stop-after-sei',str(ships),'--batch-drills','--switch-dock','--supply-poly','--ledger','ledger.tsv','--inspect','inspect.tsv','--power-log','20,39','power.tsv','--pyratite-feed','26,25,25,21,12,8','--coal-gate','67,26,40,80','--kiln-gate','61,64,100,220']
    # Keep the transfer policy next to its route. Unchanged tables retain the original collector.
    haul = Path(find(n)).with_suffix('.haul')
    if haul.is_file():
        c.extend(['--haul', str(haul.resolve())])
    with open(w+'/events.tsv','w') as o,open(w+'/err.txt','w') as e:
        result = subprocess.run(c,cwd=w,stdout=o,stderr=e)
    # FishSync returns 2 when the time horizon expires before the last ship.
    if result.returncode not in (0, 2):
        raise RuntimeError(f'{b} seed {seed} replay failed. See {w}/err.txt')
    ev=[l.split('\t') for l in open(w+'/events.tsv')]; t4=[int(f[1]) for f in ev if f[0]=='finish' and f[2]=='southeast-t4']
    return f"{b} seed {seed}: sei {[int(f[1]) for f in ev if f[0]=='sei']} T4 {t4} last {ev[-1][:3]}"
def model(n,full=False):
    write(n); return subprocess.run([EXE,'sim',f'{WORK}/{n}.mod',f'{WORK}/{n}.ord']+(['v'] if full else []),capture_output=True,text=True,env=ENV).stdout
def t4(o): return float(re.findall(r'T4 ([\d.]+)',o)[0])
def check(names):
    for tag,N in (('fitted',[n for n in names if n not in HOLD]),('held out',[n for n in names if n in HOLD])):
        e=[]
        for n in N:
            r=finishes(n).get('southeast-t4')
            if r: e.append((t4(model(n))-r,n))
        print(tag,len(e),'routes with T4, mean |error| %.1f s:'%(sum(abs(x) for x,_ in e)/max(1,len(e))),' '.join(f'{n}{x:+.0f}' for x,n in e))
def compare(n):
    o=model(n,True); real=finishes(n); d=0; print(o.split('\n')[0],'real T4',real.get('southeast-t4'))
    for l in o.split('\n'):
        if l.startswith('fin'):
            _,i,t=l.split()
            if i not in real: print(f'{i}: not finished in the replay'); break
            e=float(t)-real[i]
            if abs(e-d)>=3: print(f'{i}: real {real[i]:.0f} model {float(t):.0f} error {e:+.0f}')
            d=e
def solve(n,sec=30,temp=4,seeds=4):
    r=R(n); nm='set_'+n; make(r,nm)
    def f(s):
        o=subprocess.run([EXE,'opt',f'{WORK}/{nm}.mod',f'{WORK}/{nm}.ord',str(s),str(sec)],capture_output=True,text=True,env={**ENV,'TEMP':str(temp)}).stdout.split('\n')
        k=f'{n}-s{s}'; emit(copy.deepcopy(r),[x for x in o[1:] if x],k).save(k); return k,float(o[0].split()[1])
    with Pool(4) as p: C=list(p.map(f,range(1,int(seeds)+1)))
    with Pool(4) as p: O=list(p.map(lambda c:replay_one(c[0]),C))
    for (k,m),o in zip(C,O): print(f'{k}: model first ship {m:.0f} s | {o}')
    with open(WORK+'/solved.txt','a') as f: f.write(' '.join(k for k,_ in C)+'\n')
def fit(names,sec=40):
    p=WORK+'/solved.txt'; new=open(p).read().split() if os.path.exists(p) else []; tr=[n for n in names if n not in HOLD]+new; ho=[n for n in names if n in HOLD]
    for n in tr+ho:
        write(n); open(f'{WORK}/{n}.fin','w').write(''.join(f'{a} {b}\n' for a,b in finishes(n).items()))
    f=lambda s:subprocess.run([EXE,'fit',WORK,str(s),str(sec),PAR]+tr+['--']+ho,capture_output=True,text=True).stdout
    with Pool(6) as q: O=sorted(q.map(f,range(1,7)),key=lambda o:float(o.split()[2]))
    print('\n'.join(O[0].split('\n')[:3])); open(PAR,'w').write('\n'.join(O[0].split('\n')[3:]))
if __name__=='__main__':
    a=[x for x in sys.argv[2:] if '=' not in x]; o={k:float(v) if k in('sec','temp') else int(v) for k,v in (x.split('=') for x in sys.argv[2:] if '=' in x)}; c=sys.argv[1] if len(sys.argv)>1 else ''
    names=unpack() if c in('check','fit','compare') else []
    if c=='build': build_all()
    elif c=='check': check(names)
    elif c=='compare': compare(a[0])
    elif c=='solve': solve(a[0],**o)
    elif c=='fit': fit(names,**o)
    elif c=='replay':
        packed = pack_tables(a)
        with Pool(4) as p:
            for x in p.map(lambda n:replay_one(n,packed=packed[n],**o),a): print(x,flush=True)
    else: print(__doc__)

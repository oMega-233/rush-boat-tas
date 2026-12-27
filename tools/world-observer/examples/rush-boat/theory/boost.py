"""which overdrive projector or dome covers a building"""
from belts import *
import math,sys
tr_=lambda b: any(w in b for w in ('conveyor','node','conduit','router','sorter','gate','pump','junction','unloader','wall'))
def boosters(st):
    B=[]
    for h,k in st:
        for q in k:
            if q[0]in('overdrive-projector','overdrive-dome') and q[-1]!='-1': B.append((h[0],q[0],int(q[1])+.5,int(q[2])+.5 if q[0][-1]=='r' else int(q[2])))
    return B
GP={(22,23):1,(24,24):1,(48,28):2,(23,61):4,(60,61):16}
def mask(q,B):
    s=SZ.get(q[0],1); g=0
    for m,b,x,y in B:
        if math.hypot(int(q[1])+(s%2==0)*.5-x,int(q[2])+(s%2==0)*.5-y)<=(10 if b[-1]=='r' else 25)+s/2: g|=8 if b=='overdrive-dome' else GP.get((int(x),int(y)),0)
    return g
def modmask(k,B):
    """mask covering most of a module's producers"""
    P=[q for q in k if q[-1]!='-1' and not tr_(q[0]) and not q[0].startswith('overdrive')]; g=0
    P=[q for q in P if not q[0].endswith('drill')] or P
    for bit in (1,2,4,8,16):
        if P and sum(1 for q in P if mask(q,B)&bit)*2>len(P): g|=bit
    return g

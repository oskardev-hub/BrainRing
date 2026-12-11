import sys
def load(p):
    d={};k=None
    for l in open(p):
        l=l.rstrip('\n')
        if l.startswith('#'):k=l;d[k]=[]
        else:d[k].append(l)
    return d
c,j=load(sys.argv[1]),load(sys.argv[2])
bad=[(k,i) for k in c for i in range(min(len(c[k]),len(j.get(k,[])))) if c[k][i]!=j[k][i]]
bad+= [(k,-1) for k in c if len(c[k])!=len(j.get(k,[]))]
print("runs",len(c),"divergent",len(bad)); [print(b) for b in bad[:5]]
sys.exit(1 if bad else 0)

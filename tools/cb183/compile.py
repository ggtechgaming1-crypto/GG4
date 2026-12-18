import ctypes as c, struct as st, hashlib as h, pathlib as p, subprocess as sp, os
P=c.c_void_p
I=c.c_int
S=c.c_char_p
l=c.CDLL(os.getenv('LLVM_LIB','libLLVM.so.19.1'))
for s in ['TargetInfo','Target','TargetMC','AsmParser','AsmPrinter']: getattr(l,'LLVMInitializeAArch64'+s)()
def f(n,r,*a):
    fn=getattr(l,'LLVM'+n);fn.argtypes=a;fn.restype=r;return fn
target=P();err=S();tr=b'aarch64-linux-android'
ok=f('GetTargetFromTriple',I,S,P,P)(tr,c.byref(target),c.byref(err));assert not ok,err.value
tm=f('CreateTargetMachine',P,P,S,S,S,I,I,I)(target,tr,b'generic',b'',2,0,0)
m=f('ModuleCreateWithName',P,S)(b'cb183')
f('SetTarget',None,P,S)(m,tr)
src=p.Path('color.S').read_bytes()
f('SetModuleInlineAsm2',None,P,S,c.c_size_t)(m,src,len(src))
ok=f('TargetMachineEmitToFile',I,P,P,S,I,P)(tm,m,b'color.o',1,c.byref(err));assert not ok,err.value
out=sp.check_output(['readelf','-SW','color.o']).decode()
line=next(s for s in out.splitlines() if ' .text ' in s)
off,n=[int(x,16) for x in line.split('PROGBITS')[1].split()[1:3]]
assert n==72+56 and '.rela.text' not in out
code=p.Path('color.o').read_bytes()[off:off+n]
b=bytearray(p.Path('original.so').read_bytes())
assert h.sha256(b).hexdigest()=='f654d99da0ccdfa73852f5b3566ec38f9c8d4d2cc68f9458e1431f45e8c43d5c'
def replace(va,src):
    pos=va-0x4000
    b[pos:pos+len(src)]=src
replace(0x301ef5c,code[:72])
replace(0x302e888,code[72:])
p.Path('cb183.so').write_bytes(b)
print(h.sha256(b).hexdigest())

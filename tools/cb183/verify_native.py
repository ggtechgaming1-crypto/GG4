import subprocess as sp, struct, hashlib
from pathlib import Path
a=Path('original.so').read_bytes()
b=Path('cb183.so').read_bytes()
assert hashlib.sha256(a).hexdigest()=='f654d99da0ccdfa73852f5b3566ec38f9c8d4d2cc68f9458e1431f45e8c43d5c'
assert hashlib.sha256(b).hexdigest()=='daafac5118827744e5d30694b65a56c28cf082e475a174ae8689f34678ad7db0'
i=0x301ef5c-16384;j=0x302e888-16384
assert a[:i]==b[:i] and a[i+72:j]==b[i+72:j] and a[j+56:]==b[j+56:]
assert (0x302e888 & ~4095)+39505920+208==0x55db0d0
assert (0x302e8a8 & ~4095)+39501824+2632==0x55daa48
assert a[0x302e000-37093376+2462:][:12]==b'aj3L-iaFmyk\0'
# Resolve the actual ELF dynamic slots rather than assuming the assembler comments.
rel=sp.check_output(['readelf','-Wr','cb183.so'])
rels=sp.check_output(['c++filt'],input=rel).decode().splitlines()
for addr,sub in [(0x55db0d0,'__shared_ptr_emplace<Core::GuestCpu::detail::TypedHleCallAdapter<int (*)(unsigned int*, unsigned int, char const*, unsigned int)>'),(0x55db0d8,'vtable for Core::GuestCpu::detail::TypedHleCallAdapter<int (*)(unsigned int*, unsigned int, char const*, unsigned int)>'),(0x55daa48,'Libraries::GnmDriver::sceGnmInsertSetColorMarker()')]:
 assert any(l.startswith('%016x '%addr) and sub in l for l in rels)
# Interpret the limited instruction subset of this exact compiled leaf only.
def run(x,n,text):
 pc=0; cmp=0; wr={}; r=[x,n,text]+[0]*29
 for _ in range(24):
    w=struct.unpack_from('<I',b,i+pc*4)[0];p=pc;pc+=1
    d=w&31;t=(w>>5)&31;imm=(w>>10)&4095
    if w>>24==0xb4:
        if r[d]==0:pc=p+((w>>5)&524287)
    elif w==0xf240041f:cmp=(r[0]&3)
    elif w>>24==0x54:
        if {1:cmp!=0,3:cmp<0,8:cmp>0}[w&15]:pc=p+((w>>5)&524287)
    elif w>>24==0x71:cmp=r[t]-(imm<<(12 if (w>>22)&1 else 0))
    elif w>>24==0x51:r[d]=r[t]-imm
    elif w>>24==0x52:r[d]=(w>>5)&65535
    elif w>>24==0x72:r[d]=(r[d]&65535)|(((w>>5)&65535)<<16)
    elif w>>24==0x2a:r[d]=r[t]|(r[(w>>16)&31]<<((w>>10)&63))
    elif w>>24==0xb9:wr[r[t]+imm*4]=r[d]
    elif w==0x12800000:r[0]=-1
    elif w==0xd65f03c0:return r[0],wr
    else:raise AssertionError(hex(w))
 raise AssertionError("no return")
for n in range(3,16385):
 assert run(0x10000,n,0x20000)==(0,{0x10000:(0xc0001000|((n-2)<<16)),0x10004:0})
for args in [(0,12,100),(4097,12,100),(8192,12,0)]+[(8192,n,8192) for n in (0,1,2,16385,0xffffffff)]:
 assert run(*args)==(-1,{})
print('Checked ELF scope, adapters, leaf model over 16382 legal lengths and 8 invalid calls.')

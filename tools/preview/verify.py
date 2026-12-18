import struct as s, zipfile, hashlib, io, sys
from pathlib import Path
from cryptography import x509
from cryptography.hazmat.primitives import hashes,serialization
from cryptography.hazmat.primitives.asymmetric import padding
def i32(b,p=0):return s.unpack_from('<I',b,p)[0]
def i64(b,p=0):return s.unpack_from('<Q',b,p)[0]
def u(x):return x.to_bytes(4,'little')
def read(f):
 n=int.from_bytes(f.read(4),'little');b=f.read(n);assert len(b)==n;return b
def verify(file):
 a=Path(file).read_bytes();e=a.rfind(b'PK\x05\x06')
 c=i32(a,e+16);assert a[c-16:c]==b'APK Sig Block 42'
 b=c-i64(a,c-24)-8
 assert i64(a,b)==c-b-8
 k=b+8;v=None
 while k<c-24:
    size=i64(a,k); assert size>=4
    if i32(a,k+8)==0x7109871a:v=a[k+12:k+8+size]
    k+=size+8
 assert k==c-24 and v
 r=io.BytesIO(read(io.BytesIO(read(io.BytesIO(v)))))
 msg=read(r);sig=read(io.BytesIO(read(r)));pk=read(r)
 assert not r.read() and i32(sig)==0x103
 q=io.BytesIO(msg);dg=read(io.BytesIO(read(q)));crt=x509.load_der_x509_certificate(read(io.BytesIO(read(q))))
 assert i32(dg)==0x103
 key=crt.public_key()
 assert key.public_bytes(serialization.Encoding.DER,serialization.PublicFormat.SubjectPublicKeyInfo)==pk
 key.verify(read(io.BytesIO(sig[4:])),msg,padding.PKCS1v15(),hashes.SHA256())
 hashes256=bytearray()
 parts=(a[:b],a[c:e],a[e:e+16]+u(b)+a[e+20:])
 for part in parts:
    f=io.BytesIO(part)
    while chunk:=f.read(1048576):
        h=hashlib.sha256();h.update(bytes([165]));h.update(u(len(chunk)));h.update(chunk)
        hashes256.extend(h.digest())
 assert hashlib.sha256(bytes([90])+u(len(hashes256)//32)+hashes256).digest()==dg[8:]
 z=zipfile.ZipFile(file);assert z.testzip()==None
 for it in z.infolist():
    if not it.compress_type:
        p=it.header_offset
        off=p+30+sum(s.unpack_from('<HH',a,p+26))
        assert off%(16384 if file=='GG4.apk' and it.filename.endswith('.so') else 4)==0,it.filename
 print(file,'signed digest, CRC, alignment OK',hashlib.sha256(a).hexdigest())
 return z
z=verify('CB183.apk')
t=verify('GG4.apk')
assert t.namelist()==z.namelist()
assert {k for k in t.namelist() if z.read(k)!=t.read(k)}=={'classes4.dex','AndroidManifest.xml'}
from dex import patch
patch(t.read('classes4.dex'),True)
assert t.read('classes4.dex')==patch(z.read('classes4.dex'))
a=t.read('AndroidManifest.xml')
strings=[]
for i in range(79):
 o=352+i32(a,36+4*i);n=s.unpack_from('<H',a,o)[0]
 strings.append(a[o+2:o+2+n*2].decode('utf-16le'))
ix=lambda i: strings[i] if i<79 else None
p=8+3776;vals=[]
while p<len(a):
 tag,hlen,length=s.unpack_from('<HHI',a,p);assert length>0
 if tag==258:
    start,stride,n=s.unpack_from('<HHH',a,p+hlen+8)
    for i in range(n):
        off=p+hlen+start+stride*i
        if a[off+15]==3:
            k=ix(i32(a,off+4));v=ix(i32(a,off+16))
            if k in ('label','package','authorities','name') and ('ggtech' in v or k=='label'):
                print(k,v);vals.append(v)
 p+=length
assert set(['com.ggtech.gg4','GG4','com.ggtech.pgps4.BionicRuntimeService','com.ggtech.pgps4.MainActivity','com.ggtech.gg4.androidx-startup'])<=set(vals)

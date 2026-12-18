import os,struct,hashlib,zipfile,datetime,pathlib,copy
from cryptography import x509
from cryptography.hazmat.primitives import hashes,serialization
from cryptography.hazmat.primitives.asymmetric import rsa,padding
from cryptography.x509.oid import NameOID
from pathlib import Path
I=lambda n:struct.pack('<I',n)
L=lambda n:struct.pack('<Q',n)
lp=lambda b:I(len(b))+b
sha=lambda b:hashlib.sha256(b).digest()
base=Path('CB183.apk')
assert sha(base.read_bytes()).hex()=='c20cf50ac3626513b13a1e8363e3666a084af2f65d4c36331c006f5c0f0f6dca'
def manifest(data):
 # Retain the two fully qualified component names, update only application identity.
 b=bytearray(data)
 assert struct.unpack_from('<HHIIIIIII',b,8)==(1,28,3776,79,0,0,344,0,0)
 for i in (34,60,62,64):
    p=352+struct.unpack_from('<I',b,36+4*i)[0]
    n=struct.unpack_from('<H',b,p)[0]*2
    v=b[p+2:p+2+n].decode('utf-16le')
    nv=v.replace('CB183','GG4').replace('com.ggtech.cb183','com.ggtech.gg4')
    assert len(nv)==len(v)-2
    b[p:p+2]=struct.pack('<H',len(nv))
    b[p+2:p+2+n]=nv.encode('utf-16le').ljust(n,b'\0')
 return bytes(b)
with zipfile.ZipFile(base) as z, zipfile.ZipFile('unsigned.apk','w') as dest:
 for info in z.infolist():
    out=copy.copy(info);name=info.filename
    payload=z.read(info)
    if name=='AndroidManifest.xml':payload=manifest(payload)
    if name=='lib/arm64-v8a/libbachata_native_runtime.so':
        assert sha(payload).hex()=='daafac5118827744e5d30694b65a56c28cf082e475a174ae8689f34678ad7db0'
    if name=='classes4.dex':
        from dex import patch
        payload=patch(payload)
    out.extra=b''
    if out.compress_type==0:
        align=16384 if name.endswith('.so') else 4
        pad=-(dest.fp.tell()+30+len(name.encode())+6)%align
        out.extra=struct.pack('<HHH',0xd935,pad+2,align)+bytes(pad)
    dest.writestr(out,payload)
data=Path('unsigned.apk').read_bytes()
assert data[-22:-18]==b'PK\x05\x06'
end=data[-22:];start=struct.unpack_from('<I',end,16)[0]
assert data[start:start+4]==b'PK\x01\x02'
def digest(parts):
    chunks=[]
    for part in parts:
        for i in range(0,len(part),2**20):
            chunks.append(sha(b'\xa5'+lp(part[i:i+2**20])))
    return sha(b'\x5a'+I(len(chunks))+b''.join(chunks))
digest_value=digest((data[:start],data[start:-22],end))
# Local non-production test signing identity, private key never exported.
key=rsa.generate_private_key(public_exponent=65537,key_size=3072)
name=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,'GG4 Android preview')])
cert=(x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(key.public_key())
    .serial_number(x509.random_serial_number()).not_valid_before(datetime.datetime(2025,1,1))
    .not_valid_after(datetime.datetime(2050,1,1)).sign(key,hashes.SHA256()))
der=serialization.Encoding.DER
alg=I(0x103)
signed=lp(lp(alg+lp(digest_value)))+lp(lp(cert.public_bytes(der)))+lp(b'')
sig=key.sign(signed,padding.PKCS1v15(),hashes.SHA256())
pub=key.public_key().public_bytes(der,serialization.PublicFormat.SubjectPublicKeyInfo)
signer=lp(signed)+lp(lp(alg+lp(sig)))+lp(pub)
pair=I(0x7109871a)+lp(lp(signer))
pairs=L(len(pair))+pair
fill=(-len(pairs)-32-12)%4096
pairs+=L(fill+4)+I(0x42726577)+bytes(fill)
size=L(len(pairs)+24)
block=size+pairs+size+b'APK Sig Block 42'
with open('GG4.apk','wb') as f:
 f.write(data[:start]);f.write(block);f.write(data[start:-22]);f.write(end[:16]+I(start+len(block))+end[20:])
print('Built test APK',len(data)+len(block))

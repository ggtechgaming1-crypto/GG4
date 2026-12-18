"""Apply display names to the known CB183 DEX. Remap all affected string indices."""
import struct,hashlib,zlib,re
def rebrand(s):
 if s=='PGPS4':return s # shared storage path component
 if s=='PGPS4-Config':return 'GG4'
 hints={'Default: /sdcard/PGPS4/pkg':'Default: local package folder','Delete skipped (not in /sdcard/PGPS4/pkg)':'Delete skipped (outside package folder)','Extracted to PGPS4/games/':'Extracted to games/','PKG extracted to PGPS4/games/':'PKG extracted to games/','FEXLoader missing in /sdcard/PGPS4/runtime/fex/bin':'FEXLoader missing in runtime/fex/bin'}
 if s in hints:return hints[s]
 if s.startswith('App mein entry ke liye'):return 'GG4 ko games aur runtime ke liye storage permission dein.'
 if 'PGPS4' not in s:return s
 if 'PGPS4_' in s or '/PGPS4' in s or 'PGPS4/' in s:return s
 return s.replace('PGPS4','GG4')
def key(s):return s.encode('utf-16be','surrogatepass')
def patch(buf,check=False):
 b=bytearray(buf)
 def get(p,n=4):return int.from_bytes(b[p:p+n],'little')
 def put(p,v,n=4):b[p:p+n]=v.to_bytes(n,'little')
 def ul(p):
  v=0;t=p
  while True:
   y=b[p];v|=(y&127)<<((p-t)*7);p+=1
   if y<128:return v,p
 def enc(x):return bytes([x]) if x<128 else bytes([128|(x&127)])+enc(x>>7)
 def fix(p,n=4):
  ix=get(p,n)
  if ix!=0xffffffff:put(p,ids[ix],n)
 def leb(p,plus=0):
  i,q=ul(p)
  if i>=plus and i-plus in moved:
   nxt=enc(ids[i-plus]+plus);assert len(nxt)==q-p;b[p:q]=nxt
  return q
 assert b[:4]==b'dex\n' and get(32)==len(b)
 assert hashlib.sha1(b[32:]).digest()==b[12:32] and zlib.adler32(b[12:])==get(8)
 table=get(52);items={get(j,2):(get(j+4),get(j+8)) for j in range(table+4,table+4+12*get(table),12)}
 assert set(items)=={0,1,2,3,4,5,6,0x1000,0x1001,0x1003,0x2000,0x2001,0x2002,0x2003,0x2004,0x2005,0x2006}
 n,start=items[1]; strings=[]; packed=[];offset=items[0x2002][1]
 for i in range(n):
  pos=get(start+4*i);assert pos==offset
  length,p=ul(pos);end=b.index(0,p);offset=end+1
  raw=bytes(b[p:end]);txt=raw.replace(b'\xc0\x80',b'\0').decode('utf-8','surrogatepass')
  assert len(key(txt))==2*length
  s=rebrand(txt)
  strings.append(txt)
  if s==txt:packed.append(bytes(b[pos:offset]))
  else:packed.append(enc(len(key(s))//2)+s.encode('utf8','surrogatepass').replace(b'\0',b'\xc0\x80')+b'\0')
 assert strings==sorted(set(strings),key=key)
 new=[rebrand(t) for t in strings];assert len(set(new))==n
 order=sorted(range(n),key=lambda i:key(new[i]));ids={old:i for i,old in enumerate(order)}
 moved={i for i in ids if ids[i]!=i}
 if check:
  assert not moved and new==strings and all(x in strings for x in ('GG4','GG4 Menu','GG4 GPU Log','GG4 Log','GG4 — Storage Permission Required'))
  assert 'PGPS4' in strings or '/storage/emulated/0/PGPS4' in strings
  return
 print('display updates',sum(a!=b for a,b in zip(strings,new)),'indices moved',len(moved))
 for kind,step,off in [(2,4,0),(3,12,0),(4,8,4),(5,8,4),(6,32,16)]:
  count,base=items[kind]
  for i in range(count):
   p=base+i*step+off
   ix=get(p)
   if ix!=0xffffffff:assert new[ix]==strings[ix],(kind,strings[ix])
   fix(p)
 # Walk complete code items, including exception handler lists and payloads.
 sizes=[1]*256
 for width,ops in [(2,[2,5,8,19,21,22,25,26,28,31,32,34,35,41,*range(45,62),*range(68,110),*range(144,176),*range(208,227),254,255]),(3,[3,6,9,20,23,27,36,37,38,42,43,44,*range(110,115),*range(116,121),252,253]),(4,[250,251]),(5,[24])]:
  for op in ops:sizes[op]=width
 count,p=items[0x2001]
 for _ in range(count):
  p=(p+3)&~3;tries=get(p+6,2);length=get(p+12);p+=16;end=p+2*length
  while p<end:
   op=b[p];w=sizes[op]
   if op==0 and b[p+1]:
    ty=b[p+1];size=get(p+2,2);assert ty in (1,2,3)
    w={1:4+size*2,2:2+size*4,3:4+(size*get(p+4)+1)//2}[ty]
   if op in (26,27):
    if p in (0x59afc,0x61b5c):
     assert op==26
     if check: assert strings[get(p+2,2)]=='GG4'
     else:
      assert strings[get(p+2,2)]=='PGPS4'
      put(p+2,strings.index('PGPS4-Config'),2)
    fix(p+2,2 if op==26 else 4)
   p+=2*w
  assert p==end
  if tries:
   p=((p+3)&~3)+8*tries
   num,p=ul(p)
   for _ in range(num):
    old=p;sz,p=ul(p)
    if b[p-1]&64:sz-=1<<(7*(p-old))
    for h in range(2*abs(sz)+(sz<=0)):p=ul(p)[1]
 assert p==items[0x2003][1]
 count,p=items[0x2003]
 for _ in range(count):
  _,p=ul(p);num,p=ul(p)
  for h in range(num):p=leb(p,1)
  while b[p]:
   op=b[p];p+=1
   if op in (1,2,5,6):p=ul(p)[1]
   if op in (3,4):
    p=ul(p)[1];p=leb(p,1);p=ul(p)[1]
    if op==4:p=leb(p,1)
   if op==9:p=leb(p,1)
  p+=1
 assert (p+3)&~3==items[0x1001][1]
 def annotation(p):
  _,p=ul(p);num,p=ul(p)
  for h in range(num):p=value(leb(p))
  return p
 def array(p):
  num,p=ul(p)
  for h in range(num):p=value(p)
  return p
 def value(p):
  tag=b[p]&31;w=1+(b[p]>>5);p+=1
  if tag==28:return array(p)
  if tag==29:return annotation(p)
  if tag in (30,31):return p
  if tag==23:fix(p,w)
  return p+w
 count,p=items[0x2004]
 for _ in range(count):p=annotation(p+1)
 assert p==items[0x2000][1]
 count,p=items[0x2005]
 for _ in range(count):p=array(p)
 assert (p+3)&~3==items[0x1003][1]
 p=items[0x2002][1]
 for i,old in enumerate(order):
  put(start+4*i,p);part=packed[old];b[p:p+len(part)]=part;p+=len(part)
 assert p<=offset
 b[p:offset]=bytes(offset-p)
 b[12:32]=hashlib.sha1(b[32:]).digest();put(8,zlib.adler32(b[12:]))
 patch(b,True)
 return bytes(b)
if __name__=='__main__':
 import zipfile
 d=zipfile.ZipFile('CB183.apk').read('classes4.dex')
 open('gg.dex','wb').write(patch(d))

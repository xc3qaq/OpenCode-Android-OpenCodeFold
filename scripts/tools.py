import concurrent.futures, hashlib, io, lzma, os, posixpath, subprocess, re, tarfile
from pathlib import Path

def fetch(pkg):
    url, checksum = packages[pkg]
    file = Path(pkg+'.deb')
    if not file.exists():
        subprocess.run(['curl','-fsSL','--retry','3', 'https://ports.ubuntu.com/ubuntu-ports/'+url,'-o',file],check=True)
    if hashlib.sha256(file.read_bytes()).hexdigest()!=checksum:
        raise ValueError(pkg)
    return file

packages={}
for entry in lzma.open('main.xz','rt').read().split('\n\n'):
    fields=dict(re.findall(r'^(Package|Filename|SHA256): (.*)$',entry,re.M))
    if fields:
        packages[fields['Package']]=(fields['Filename'],fields['SHA256'])
names='libcurl3t64-gnutls libexpat1 libbrotli1 libgssapi-krb5-2 libldap2 libnghttp2-14 libpsl5t64 librtmp1 libssh-4 libkrb5-3 libk5crypto3 libkrb5support0 libkeyutils1 libsasl2-2 libsasl2-modules-db ca-certificates'.split()
def pack(entries):
    buf=io.BytesIO()
    with tarfile.open(fileobj=buf,mode='w',format=tarfile.GNU_FORMAT) as out:
        for m, f in entries:
            out.addfile(m,f)
    return buf.getvalue()

def target_exists(m):
    name=posixpath.normpath(m.name)
    rel=m.linkname.lstrip('/') if m.linkname.startswith('/') else posixpath.join(posixpath.dirname(name),m.linkname)
    return os.path.exists(os.path.join('tools-base',posixpath.normpath(rel)))

links=[]
with concurrent.futures.ThreadPoolExecutor(6) as pool:
    for file in pool.map(fetch,names):
        data=subprocess.check_output(['bsdtar','-xOf',file,'data.tar.*'])
        raw=subprocess.run(['zstd','-dc'],input=data,capture_output=True,check=True).stdout
        with tarfile.open(fileobj=io.BytesIO(raw),mode='r:') as tf:
            plain=[]
            for m in tf:
                if m.issym():
                    links.append(m)
                else:
                    plain.append((m,tf.extractfile(m) if m.isfile() else None))
            subprocess.run(['bsdtar','-xf','-','-C','tools-base'],input=pack(plain),check=True)
while links:
    ready=[m for m in links if target_exists(m)]
    if not ready:
        raise RuntimeError('Unresolved symlinks: '+', '.join(m.name for m in links))
    subprocess.run(['bsdtar','-xf','-','-C','tools-base'],input=pack([(m,None) for m in ready]),check=True)
    ids={id(m) for m in ready}
    links=[m for m in links if id(m) not in ids]
certs=Path('tools-base/etc/ssl/certs')
certs.mkdir(exist_ok=True,parents=True)
(certs/'ca-certificates.crt').write_bytes(b''.join(f.read_bytes() for f in sorted(Path('tools-base/usr/share/ca-certificates').rglob('*.crt'))))

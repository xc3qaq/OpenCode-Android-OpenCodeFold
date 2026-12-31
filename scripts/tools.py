import concurrent.futures, hashlib, lzma, subprocess, re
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
with concurrent.futures.ThreadPoolExecutor(6) as pool:
    for file in pool.map(fetch,names):
        data=subprocess.check_output(['bsdtar','-xOf',file,'data.tar.*'])
        for attempt in range(3):
            r=subprocess.run(['bsdtar','-xf','-','-C','tools-base'],input=data,capture_output=True)
            if r.returncode==0:
                break
        else:
            raise RuntimeError(r.stderr.decode(errors='replace'))
certs=Path('tools-base/etc/ssl/certs')
certs.mkdir(exist_ok=True,parents=True)
(certs/'ca-certificates.crt').write_bytes(b''.join(f.read_bytes() for f in sorted(Path('tools-base/usr/share/ca-certificates').rglob('*.crt'))))

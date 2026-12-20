import http.server, threading, time, os, zipfile, json, hashlib, secrets
from seafox_sign import SeafoxSign
from selenium import webdriver
from selenium.webdriver.common.by import By
SB="sandbox allow-scripts allow-forms allow-popups allow-popups-to-escape-sandbox allow-modals allow-downloads allow-top-navigation-by-user-activation; frame-ancestors 'none'"
def page(v): return ('<!doctype html><html><head><meta charset="utf-8"><meta name="keel-locked" content="%s"><title>start</title></head><body><p id=r></p><script type="application/json" id="keel-key"></script><script>const b=document.getElementById("keel-key"),k=b.textContent;b.textContent="";document.getElementById("r").textContent=k?"KEY "+JSON.parse(k).length+" origin "+origin:"FORM"</script>' % v).encode()
# A site with a server (SITE-SIGN.md), the page's code as written there. The same site on port 8124 has no grant.
APP=open('SITE-SIGN.md').read().split('```js\n')[1].split('```')[0]
A='http://localhost:8123'; seafox=SeafoxSign('myapp',A,'signers.json'); signed_in={}; answers=[]
def app(who): return ('<!doctype html><p id=r>%s</p><script type=module>window.heard=0;document.addEventListener("seafox-signed",()=>heard++);%s</script><p id=end>END</p>' % ('SIGNED IN' if who else 'SIGN IN FORM', '' if who else APP)).encode()
BARE=b'<!doctype html><p id=r>SIGN IN FORM</p><script>window.heard=0;document.addEventListener("seafox-signed",()=>heard++);document.dispatchEvent(new CustomEvent("seafox-sign",{detail:JSON.stringify({v:1,grant:"myapp",challenge:"c".repeat(43)})}))</script>'   # asks with a made-up challenge
TAIL=('<p>金曜日</p>'*200000+'<p id=end>END</p>').encode()
class H(http.server.BaseHTTPRequestHandler):
    protocol_version='HTTP/1.1'
    def log_message(s,*a): pass
    def sid(s): return dict(x.strip().split('=',1) for x in (s.headers.get('Cookie') or '').split(';') if '=' in x).get('s%d'%s.server.server_port)
    def send(s,b,code=200,kind='text/html',*h):
        s.send_response(code); s.send_header('Content-Type',kind); s.send_header('Content-Length',str(len(b)))
        for k,v in h: s.send_header(k,v)
        s.end_headers(); s.wfile.write(b)
    def do_POST(s):
        b=s.rfile.read(int(s.headers['Content-Length']))
        if s.path=='/signer':   # what the box would have from the sync
            k=b.decode(); json.dump({'v':1,'signers':{hashlib.sha256(k.encode()).hexdigest()[:32]:k},'grants':{'myapp':A}},open('signers.json','w')); return s.send(b'ok')
        who=seafox.check(s.sid(),json.loads(b)); answers.append((s.server.server_port,bool(who)))
        if not who: return s.send(b'no',403)
        new=secrets.token_hex(8); signed_in[new]=who; s.send(b'ok',200,'text/plain',('Set-Cookie','s8123=%s; Path=/; HttpOnly; SameSite=Strict'%new))
    def do_GET(s):
        if s.path=='/seafox/challenge': return s.send(json.dumps({'challenge':seafox.challenge(s.sid())}).encode(),200,'application/json')
        if s.path.startswith('/bare'): return s.send(BARE,200,'text/html',*([('Content-Security-Policy','sandbox allow-scripts')] if 'box' in s.path else []))
        if s.path.startswith('/app'): return s.send(app(signed_in.get(s.sid())),200,'text/html',('Set-Cookie','s%d=%s; Path=/; HttpOnly; SameSite=Strict'%(s.server.server_port,s.sid() or secrets.token_hex(8))))
        if s.path=='/frame/': return s.send(b'<!doctype html><iframe src="/app/"></iframe>')
        p=s.path; evil=p=='/evil/'; cut='cut' in p
        b=b'<!doctype html><script>function go(){window.w=window.open("/trip-1/")}</script><button onclick="go()">x</button>' if evil else page('1' if 'v1' in p else '2')+TAIL
        s.send_response(200); s.send_header('Content-Type','text/html; charset=utf-8'); s.send_header('Content-Length',str(len(b)))
        if not evil: s.send_header('Content-Security-Policy',SB); s.send_header('Cross-Origin-Opener-Policy','same-origin')
        s.end_headers()
        if cut: s.wfile.write(b[:len(b)//2]); s.wfile.flush(); s.close_connection=True; return
        if 'slow' in p: s.wfile.write(b[:3000]); s.wfile.flush(); time.sleep(4); b=b[3000:]
        s.wfile.write(b)
for port in (8123,8124): threading.Thread(target=http.server.ThreadingHTTPServer(('127.0.0.1',port),H).serve_forever,daemon=True).start()
with zipfile.ZipFile('/tmp/t.xpi','w') as z:
    for f in os.listdir('ext'): z.write('ext/'+f,f)
o=webdriver.FirefoxOptions(); o.add_argument('-headless'); o.binary_location=os.path.abspath('firefox/firefox'); o.page_load_strategy='none'
d=webdriver.Firefox(options=o, service=webdriver.FirefoxService(os.path.abspath('geckodriver')))
print('Firefox',d.capabilities['browserVersion'],flush=True)
d.install_addon('/tmp/t.xpi',temporary=True); time.sleep(3)
def r():
    try: return d.find_element(By.ID,'r').text
    except Exception as e: return type(e).__name__
def end(): return bool(d.find_elements(By.ID,'end'))
for n in ('trip-1','other','trip-v1','trip-cut','trip-slow'):
    d.get(f'http://localhost:8123/{n}/'); time.sleep(2); a=r(),end(); time.sleep(4); print(n,'at 2 s:',a,'| at 6 s:',(r(),end()),flush=True)
d.refresh(); time.sleep(6); print('reload:',r(),flush=True)
d.get('http://localhost:8123/evil/'); time.sleep(2); d.find_element(By.TAG_NAME,'button').click(); time.sleep(5)
d.switch_to.window(d.window_handles[-1]); print('opened by another page:',r(),flush=True)
d.switch_to.window(d.window_handles[0])
heard=lambda: d.execute_script('return window.heard')
d.get('http://localhost:8124/app/'); time.sleep(4); print('sign, no grant:',r(),'heard',heard(),'answers',answers,flush=True)
d.get(A+'/frame/'); time.sleep(4); d.switch_to.frame(0); print('sign, in a frame:',r(),'heard',heard(),'answers',answers,flush=True); d.switch_to.default_content()
for p in ('bare','bare-box'): d.get(A+f'/{p}/'); time.sleep(4); print('sign,',p,'heard',heard(),flush=True)
d.get(A+'/app/'); time.sleep(4); print('sign, with a grant:',r(),'answers',answers,flush=True)
d.quit()

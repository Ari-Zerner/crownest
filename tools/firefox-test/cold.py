# A locked page opened from outside Firefox, the way Ari taps a link in another app: with Firefox closed, then already running.
# The add-on is installed for good (Developer Edition allows that), so Firefox remembers its listeners between starts as it does Seafox's.
import http.server, os, subprocess, sys, threading, time, zipfile
from selenium import webdriver
SB="sandbox allow-scripts allow-forms allow-popups allow-popups-to-escape-sandbox; frame-ancestors 'none'"
PAGE='''<!doctype html><meta name="keel-locked" content="2"><script type="application/json" id="keel-key"></script>
<script>new Image().src="/saw?"+(document.getElementById("keel-key").textContent?"KEY":"FORM")+"&"+location.pathname</script><button onclick="window.open('/trip-cut/')">x</button>'''.encode()
saw=[]
class H(http.server.BaseHTTPRequestHandler):
    def log_message(s,*a): pass
    def do_GET(s):
        if s.path.startswith('/saw?'): saw.append(s.path[5:]); s.send_response(204); return s.end_headers()
        if 'trip' not in s.path: s.send_response(404); return s.end_headers()
        s.send_response(200); s.send_header('Content-Type','text/html'); s.send_header('Content-Security-Policy',SB); s.send_header('Cross-Origin-Opener-Policy','same-origin'); s.end_headers(); s.wfile.write(PAGE)
threading.Thread(target=http.server.ThreadingHTTPServer(('127.0.0.1',8123),H).serve_forever,daemon=True).start()
B=os.path.abspath('firefox/firefox')
def one(ext):
    prof='/tmp/prof-'+ext; os.makedirs(prof); xpi='/tmp/'+ext+'.xpi'
    with zipfile.ZipFile(xpi,'w') as z:
        for f in os.listdir(ext): z.write(ext+'/'+f,f)
    o=webdriver.FirefoxOptions(); o.binary_location=B
    for a in ('-headless','-profile',prof): o.add_argument(a)
    for k,v in {'xpinstall.signatures.required':False,'extensions.autoDisableScopes':0,'browser.shell.checkDefaultBrowser':False,'browser.aboutwelcome.enabled':False,'datareporting.policy.dataSubmissionEnabled':False}.items(): o.set_preference(k,v)
    d=webdriver.Firefox(options=o,service=webdriver.FirefoxService(os.path.abspath('geckodriver')))
    d.install_addon(xpi,temporary=False)
    time.sleep(8); d.get('http://localhost:8123/trip-1/'); time.sleep(3); print(ext,'just installed:',saw,flush=True); saw.clear(); d.quit(); time.sleep(3)
    for n in (1,2,3):
        p=subprocess.Popen([B,'-headless','-profile',prof,'http://localhost:8123/trip-1/'],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        time.sleep(14); print(ext,'start',n,'with the link:',saw,flush=True); saw.clear()
        p.terminate(); p.wait(); time.sleep(2)
for e in sys.argv[1:]: one(e)

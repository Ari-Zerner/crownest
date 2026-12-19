# Headless check of extension/cookies.js on real sites; prints what it clicked per URL. The box is in the US, so many
# sites show no banner. Run: PLAYWRIGHT_BROWSERS_PATH=/root/.local/share/ms-playwright systemd-run --scope -q -p MemoryMax=900M \
#   /root/.local/share/browser-venv/bin/python -u tools/cookie-check.py URL...   (about 30 s a site on this box)
import sys, asyncio
from playwright.async_api import async_playwright
JS=open('/root/projects/browser/extension/cookies.js').read()
SITES=sys.argv[1:]
async def main():
    async with async_playwright() as p:
        b=await p.chromium.launch()
        for url in SITES:
            ctx=await b.new_context(locale='en-GB', viewport={'width':412,'height':900}, user_agent='Mozilla/5.0 (Android 14; Mobile; rv:146.0) Gecko/146.0 Firefox/146.0')
            pg=await ctx.new_page()
            clicks=[]
            await pg.expose_function('seafoxLog', lambda s: clicks.append(s))
            await ctx.add_init_script("HTMLElement.prototype._c=HTMLElement.prototype.click;HTMLElement.prototype.click=function(){window.seafoxLog((this.id||this.className||'')+' | '+(this.innerText||'').slice(0,40));return this._c()}")
            try:
                await pg.goto(url, timeout=20000, wait_until='domcontentloaded'); await pg.wait_for_timeout(4000)
                for f in pg.frames:
                    try: await f.evaluate(JS)
                    except Exception as e: pass
                await pg.wait_for_timeout(4000)
            except Exception as e: clicks.append('ERR '+str(e)[:60])
            print(url, '->', clicks or 'no click')
            await ctx.close()
        await b.close()
asyncio.run(main())

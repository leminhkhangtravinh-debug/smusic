# Ghep ban web vao thu muc site/
import shutil, os
os.makedirs("site", exist_ok=True)
for f in ("sync.js", "logo.svg"): shutil.copy("app/src/main/assets/" + f, "site/" + f)
shutil.copytree("app/src/main/assets/ui", "site/ui", dirs_exist_ok=True)
for f in ("web.js", "sw.js", "manifest.webmanifest", "icon.png"): shutil.copy("web/" + f, "site/" + f)
s = open("app/src/main/assets/index.html", encoding="utf-8").read()
head = '''<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="apple-mobile-web-app-capable" content="yes"><meta name="apple-mobile-web-app-title" content="S-Bảo hành">
<link rel="apple-touch-icon" href="icon.png"><link rel="manifest" href="manifest.webmanifest">'''
old = '<meta name="viewport" content="width=device-width,initial-scale=1">'
assert s.count(old) == 1 and s.count("</header>") == 1
s = s.replace(old, head).replace("</header>", '</header><script src="qrcode.js"></script><script src="scanner.js"></script><script src="web.js"></script>')
open("site/index.html", "w", encoding="utf-8").write(s)
open("site/.nojekyll", "w").close()

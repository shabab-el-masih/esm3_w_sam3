#!/usr/bin/env python3
# بناء «احفظها تحفظك — اسمع وسمّع الكتاب المقدس» من الأجزاء
#   python3 build5.py       -> نسخة APK (فيديو مدمج)  /downloads/ehfazha-tahfazak.html
#   python3 build5.py web   -> نسخة الويب             /downloads/ehfazha-tahfazak-web.html
import sys, os, base64, hashlib

HERE = os.path.dirname(os.path.abspath(__file__))
PARTS = ['s1_head.html','s2_body.html','s3_core.html','s4_screens.html','s5_tools.html','s6_games.html','s7_audio.html']

def build(mode='apk'):
    chunks = [open(os.path.join(HERE,p), encoding='utf-8').read() for p in PARTS]
    html = '\n'.join(chunks)
    # الفيديو مدمج في النسختين (قرار عماد ٢٩ ديسمبر: نسخة الويب كمان)
    mp4 = os.path.join(HERE,'intro.mp4')
    if not os.path.exists(mp4): mp4 = os.path.join(HERE,'..','intro.mp4')
    b64 = base64.b64encode(open(mp4,'rb').read()).decode('ascii')
    tag = '<source src="intro.mp4" type="video/mp4">'
    tagnew = '<source src="data:video/mp4;base64,%s" type="video/mp4">' % b64
    assert tag in html, 'video tag not found'
    html = html.replace(tag, tagnew)
    if mode == 'apk':
        out = os.environ.get('OUT_APK','/downloads/ehfazha-tahfazak.html')
    else:
        out = os.environ.get('OUT_WEB','/downloads/ehfazha-tahfazak-web.html')
    data = html.encode('utf-8')
    os.makedirs(os.path.dirname(out), exist_ok=True)
    open(out,'wb').write(data)
    md5 = hashlib.md5(data).hexdigest()
    print('%s  %s bytes  %.2f MB  md5=%s' % (out, len(data), len(data)/1048576, md5))
    return out, md5

if __name__ == '__main__':
    build(sys.argv[1] if len(sys.argv)>1 else 'apk')

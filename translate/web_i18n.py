#!/usr/bin/env python3
"""Mete las traducciones del Web Player (translate/web-player.txt) dentro de app/src/main/assets/web/index.html
(entre /*I18N*/ y /*/I18N*/) y avisa de los textos T('…','…') que falten por traducir."""
import json, re, sys, os
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
html_p = os.path.join(root, 'app/src/main/assets/web/index.html')
s = open(html_p, encoding='utf-8').read()
pat = re.compile(r"T\(\s*(['\"`])((?:\\.|(?!\1).)*)\1\s*,\s*(['\"`])((?:\\.|(?!\3).)*)\3\s*\)", re.S)
def ph(x):
    i = [0]
    def r(m):
        k = i[0]; i[0] += 1; return '{%d}' % k
    return re.sub(r"\$\{[^}]*\}", r, x).replace("\\'", "'")
used = {ph(m.group(2)) for m in pat.finditer(s)}
langs = ['pt', 'fr', 'de', 'it']
d = {l: {} for l in langs}
for line in open(os.path.join(root, 'translate/web-player.txt'), encoding='utf-8'):
    line = line.rstrip('\n')
    if not line or line.startswith('#'): continue
    p = line.split('|')
    if len(p) != 5: sys.exit('Línea mal: ' + line)
    for i, l in enumerate(langs): d[l][p[0]] = p[i + 1]
missing = sorted(k for k in used if k not in d['pt'])
for k in missing: print('FALTA:', k)
js = '/*I18N*/' + json.dumps(d, ensure_ascii=False, separators=(',', ':')) + '/*/I18N*/'
s2 = re.sub(r"/\*I18N\*/.*?/\*/I18N\*/", lambda m: js, s, flags=re.S)
if s2 == s and '/*I18N*/' not in s: sys.exit('No están las marcas /*I18N*/ en el HTML')
open(html_p, 'w', encoding='utf-8').write(s2)
print(len(d['pt']), 'textos ·', len(missing), 'sin traducir')

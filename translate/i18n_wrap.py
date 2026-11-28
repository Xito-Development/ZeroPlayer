#!/usr/bin/env python3
"""Envuelve los textos de la interfaz en I18n.L(...) y extrae las claves a translate/keys.json."""
import os, re, json, sys
ROOT = sys.argv[1]
SRC = os.path.join(ROOT, 'app/src/main/java/dev/xito/player')
SKIP_FILES = {'data/I18n.kt', 'features/VoiceAssistant.kt', 'features/Lyrics.kt', 'features/SongId.kt', 'data/Prefs.kt'}
COLLECT_ONLY = {'features/SongId.kt'}
LINE_SKIP = ('Log.', 'const val', 'getString(', 'putString(', 'getInt(', 'getBoolean(', 'putInt(', 'putBoolean(', 'getLong(', 'putLong(',
             'setRequestProperty', 'Regex(', 'createMulticastLock', 'MediaSessionCompat(', 'import ', 'package ', 'addOption(', 'getSharedPreferences(')
keys = set()

def unescape(s):
    return re.sub(r'\\(.)', lambda m: {'n': '\n', 't': '\t', '"': '"', '\\': '\\', '$': '$', "'": "'"}.get(m.group(1), m.group(1)), s)

def parse_literal(src, i):
    """src[i] == '"'. Devuelve (fin, partes) donde partes = [('t', texto_crudo) | ('e', expr)]."""
    j = i + 1; parts = []; buf = ''
    while j < len(src):
        c = src[j]
        if c == '\\': buf += src[j:j+2]; j += 2; continue
        if c == '"': parts.append(('t', buf)); return j + 1, parts
        if c == '$' and j + 1 < len(src):
            n = src[j+1]
            if n == '{':
                depth = 1; k = j + 2
                while k < len(src) and depth:
                    if src[k] == '"':
                        k, _ = parse_literal(src, k); continue
                    if src[k] == '{': depth += 1
                    elif src[k] == '}': depth -= 1
                    k += 1
                parts.append(('t', buf)); buf = ''
                parts.append(('e', src[j+2:k-1])); j = k; continue
            if n.isalpha() or n == '_':
                m = re.match(r'[A-Za-z_][A-Za-z0-9_]*', src[j+1:])
                parts.append(('t', buf)); buf = ''
                parts.append(('e', m.group(0))); j += 1 + len(m.group(0)); continue
        buf += c; j += 1
    raise ValueError('literal sin cerrar')

def is_ui(text):
    t = text
    if not re.search(r'[A-Za-zÀ-ÿ]{2,}', t): return False
    if t.startswith(('-', '%', '#', '.', '/')) or '://' in t: return False
    if ' ' not in t.strip() and re.search(r'[./_:=]', t.replace('…', '')): return False
    if ' ' in t.strip() or re.search(r'[À-ÿ¿¡«»…]', t) or re.match(r'[A-ZÁÉÍÓÚÑ¿¡«]', t): return True
    return False

def transform(src, collect_only=False):
    out = []; i = 0; n = len(src)
    while i < n:
        c = src[i]
        if src.startswith('//', i):
            e = src.find('\n', i); e = n if e < 0 else e; out.append(src[i:e]); i = e; continue
        if src.startswith('/*', i):
            e = src.find('*/', i) + 2; out.append(src[i:e]); i = e; continue
        if src.startswith('"""', i):
            e = src.find('"""', i + 3) + 3
            while e < n and src[e] == '"': e += 1
            out.append(src[i:e]); i = e; continue
        if c == "'":
            m = re.match(r"'(\\.|[^\\'])'", src[i:])
            if m: out.append(m.group(0)); i += len(m.group(0)); continue
        if c == '"':
            end, parts = parse_literal(src, i)
            raw = src[i:end]
            line_start = src.rfind('\n', 0, i) + 1; line_end = src.find('\n', i); line = src[line_start:line_end]
            before = src[max(0, i - 7):i]
            after = src[end:end + 5]
            key = ''; args = []
            for kind, v in parts:
                if kind == 't': key += v
                else: key += '{%d}' % len(args); args.append(v)
            runtime_key = unescape(key)
            already = before.endswith('L(')
            if already:
                keys.add(runtime_key); out.append(raw); i = end; continue
            if any(s in line for s in LINE_SKIP) or after.startswith(' to "') or not is_ui(re.sub(r'\{\d+\}', '', runtime_key)):
                # Procesa expresiones internas por si llevan textos.
                if any(k == 'e' for k, _ in parts) and not collect_only:
                    rebuilt = '"'
                    for kind, v in parts:
                        rebuilt += v if kind == 't' else '${' + transform(v) + '}'
                    out.append(rebuilt + '"')
                else: out.append(raw)
                i = end; continue
            keys.add(runtime_key)
            if collect_only: out.append(raw); i = end; continue
            arg_src = ''.join(', ' + transform(a) for a in args)
            out.append('I18n.L("' + key + '"' + arg_src + ')'); i = end; continue
        out.append(c); i += 1
    return ''.join(out)

for dp, _, files in os.walk(SRC):
    for f in files:
        if not f.endswith('.kt'): continue
        p = os.path.join(dp, f); rel = os.path.relpath(p, SRC)
        if rel in SKIP_FILES and rel not in COLLECT_ONLY:
            # Igualmente recoge las claves de I18n.L ya escritas.
            transform(open(p).read(), collect_only=True); continue
        src = open(p).read()
        new = transform(src, collect_only=rel in COLLECT_ONLY)
        if new != src:
            if 'import dev.xito.player.data.I18n' not in new and not new.startswith('package dev.xito.player.data\n'):
                new = re.sub(r'(package [^\n]+\n)', r'\1\nimport dev.xito.player.data.I18n\n', new, count=1)
            open(p, 'w').write(new)
            print('modificado', rel)
os.makedirs(os.path.join(ROOT, 'translate'), exist_ok=True)
json.dump(sorted(keys), open(os.path.join(ROOT, 'translate/keys.json'), 'w'), ensure_ascii=False, indent=0)
print(len(keys), 'claves')

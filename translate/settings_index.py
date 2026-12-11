#!/usr/bin/env python3
"""Genera app/.../ui/screens/SettingsIndex.kt: cada opción de Ajustes con su sección, para el buscador.
Ejecutar después de añadir o cambiar ajustes:  python3 translate/settings_index.py"""
import re, os
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
src = os.path.join(root, 'app/src/main/java/dev/xito/player/ui/screens/ExploreSettings.kt')
out = os.path.join(root, 'app/src/main/java/dev/xito/player/ui/screens/SettingsIndex.kt')
s = open(src, encoding='utf-8').read()

def blocks():
    """(sección, texto del bloque) para cada rama `Section.X -> {…}` o `Section.X -> Funcion(…)`."""
    page = s[s.index('private fun SettingsPage'):]
    for m in re.finditer(r'\n\s*((?:Section\.[A-Z]+,?\s*)+)->\s*', page):
        secs = re.findall(r'Section\.([A-Z]+)', m.group(1))
        rest = page[m.end():]
        if rest.startswith('{'):
            depth = 0
            for i, ch in enumerate(rest):
                depth += ch == '{'; depth -= ch == '}'
                if depth == 0: body = rest[:i]; break
        else:
            fn = re.match(r'(\w+)\(', rest)
            body = ''
            if fn:
                f = re.search(r'private fun ' + fn.group(1) + r'\(.*?\n}\n', s, re.S)
                body = f.group(0) if f else ''
        # Selectores en su propia función (p. ej. AppIconPicker()): se mira también dentro.
        for fn in set(re.findall(r'\b(\w+Picker)\(\)', body)):
            f = re.search(r'private fun ' + fn + r'\(.*?\n}\n', s, re.S)
            if f: body += f.group(0)
        for sec in secs: yield sec, body

pat = re.compile(r'(SwitchItem|ChoiceItem|StepItem)\(\s*(?:I18n\.L\()?"((?:[^"\\]|\\.)+)"\)?\s*,\s*(?:(?:if \([^)]*\) )?(?:I18n\.L\()?"((?:[^"\\]|\\.)*)")?')
title = re.compile(r'Text\(I18n\.L\("((?:[^"\\]|\\.)+)"[^)]*\), style = MaterialTheme\.typography\.titleSmall')
items, seen = [], set()
for sec, body in blocks():
    if sec == 'HIDDEN': continue
    for m in pat.finditer(body):
        k = (m.group(2), sec)
        if k not in seen: seen.add(k); items.append((m.group(2), (m.group(3) or '') if '{' not in (m.group(3) or '') else '', sec))
    for m in title.finditer(body):
        k = (m.group(1), sec)
        if k not in seen: seen.add(k); items.append((m.group(1), '', sec))

with open(out, 'w', encoding='utf-8') as f:
    f.write('package dev.xito.player.ui.screens\n\n// Generado por translate/settings_index.py: no editar a mano.\n\n')
    f.write('/** Opciones de Ajustes para el buscador: título, explicación (en español, se traducen al mostrar) y sección. */\n')
    f.write('internal val SETTINGS_INDEX: List<Triple<String, String, String>> = listOf(\n')
    for t, d, sec in items:
        f.write('    Triple("%s", "%s", "%s"),\n' % (t, d, sec))
    f.write(')\n')
print(len(items), 'opciones')

#!/usr/bin/env python3
"""Lastnik 14. 12. 2026: opozorilo o roju (IP) ne sme biti skrito za zaslonom »Pripravljam«."""
import re, sys
s = open('src/main/kotlin/si/safeer/tv/os/GlasbaActivity.kt', encoding='utf-8').read()
m = re.search(r'private fun opozoriPredRojem\(.*?\n    }\n', s, re.S)
t = m.group(0) if m else ''
i, j = t.find('zapriCePripravlja(prekliciPriprave = false)'), t.find('okno.show()')
ok = m is not None and 0 <= i < j
print('ok: zaslon Pripravljam se zapre pred opozorilom' if ok else 'NAPAKA: opozorilo je lahko skrito za zaslonom Pripravljam')
sys.exit(0 if ok else 1)

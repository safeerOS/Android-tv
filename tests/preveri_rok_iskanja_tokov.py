#!/usr/bin/env python3
"""Lastnik 14. 12. 2026: zbiranje tokov ne caka dlje od roka dodatkov (6 s); Usenet ga ne podaljsa."""
import re, sys
os_ = open('src/main/kotlin/si/safeer/tv/os/GlasbaActivity.kt', encoding='utf-8').read()
pr = open('src/main/kotlin/si/safeer/tv/os/OsPravila.kt', encoding='utf-8').read()
napake = []
if 'if (usenet != null) maxOf(rokMs' in os_: napake.append('Usenet spet podaljsa rok zbiranja za vse')
if 'else rokMs\n' not in os_ or 'UsenetLastni.samo(this)) maxOf(rokMs' not in os_: napake.append('rok zbiranja: samo izbrani Usenet ohrani ponovitve, ostali rok dodatkov')
if 'if (vZivo) 7_000L else 6_000L' not in pr: napake.append('rok tokov za film ni 6 s')
print('\n'.join(napake) or 'ok: rok iskanja tokov 6 s, Usenet ga ne podaljsa'); sys.exit(1 if napake else 0)

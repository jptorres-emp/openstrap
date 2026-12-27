"""Keeps the fork's Portuguese (res/values-pt) in step after a merge of the original: drops the Portuguese for any
text the original removed (or marked untranslatable), which lint fails on as ExtraTranslation, and for any whose
placeholders no longer match the English (a %d become %s, a value fewer), which would throw when the app formats it
and which lint fails on as StringFormatMatches. Lists the text the Portuguese is missing or whose English changed
since BASE, for the sync's summary. New or dropped text shows in English until it is translated.

Usage: pt_sync.py RES_DIR BASE_REV > summary.md
"""
import os
import re
import subprocess
import sys

NAME = re.compile(r'<(string|plurals)\s+name="([^"]+)"([^>]*)>')


def declared(text):
    """The names a strings file declares, and those marked translatable="false"."""
    names, fixed = set(), set()
    for kind, name, attrs in NAME.findall(text):
        (fixed if 'translatable="false"' in attrs else names).add(name)
    return names, fixed


def placeholders(inner):
    """
    The format placeholders of a string's or plural's text, by argument and type: {('1', 's'), ('2', 'd')}. An
    unnumbered one takes the next argument, as Java formats it, so `%d de %d` and `%1$d de %2$d` are the same.
    """
    found = set()
    items = re.findall(r'<item[^>]*>(.*?)</item>', inner, re.S) or [inner]
    for text in items:
        implicit = 0
        for index, kind in re.findall(r'%(?:(\d+)\$)?[-#+ 0,(]*\d*(?:\.\d+)?([a-zA-Z%])', re.sub(r'<[^>]+>', '', text)):
            if kind in ('%', 'n'):
                continue
            if not index:
                implicit += 1
                index = str(implicit)
            found.add((index, kind))
    return found


def texts(text):
    """
    Each string's or plural's raw text, by kind and name: a string and a plural can share a name (you_profile_age), and
    each is its own entry.
    """
    return {(m.group(1), m.group(2)): m.group(3)
            for m in re.finditer(r'<(string|plurals)\s+name="([^"]+)"[^>]*>(.*?)</\1>', text, re.S)}


def english(text):
    """Each string's or plural's text, by kind and name, to see which changed."""
    return {k: re.sub(r'\s+', ' ', v).strip() for k, v in texts(text).items()}


def prune(text, keep, drop=frozenset()):
    """
    [text] without the strings and plurals whose names aren't in [keep], nor those in [drop] (by kind and name), one
    block at a time.
    """
    lines, out, skip = text.split('\n'), [], None
    for line in lines:
        if skip is not None:
            if f'</{skip}>' in line:
                skip = None
            continue
        m = NAME.search(line)
        if m and (m.group(2) not in keep or (m.group(1), m.group(2)) in drop):
            if f'</{m.group(1)}>' not in line:
                skip = m.group(1)
            continue
        out.append(line)
    return '\n'.join(out)


def main(res, base):
    values, pt = os.path.join(res, 'values'), os.path.join(res, 'values-pt')
    names, fixed, now, specs = set(), set(), {}, {}
    for f in sorted(os.listdir(values)):
        if f.startswith('strings') and f.endswith('.xml'):
            text = open(os.path.join(values, f), encoding='utf-8').read()
            n, x = declared(text)
            names |= n
            fixed |= x
            now.update(english(text))
            specs.update({k: placeholders(v) for k, v in texts(text).items()})
    have, dropped, unmatched = set(), [], []
    for f in sorted(os.listdir(pt)):
        path = os.path.join(pt, f)
        text = open(path, encoding='utf-8').read()
        n, _ = declared(text)
        gone = sorted(n - names)
        wrong = sorted(k for k, v in texts(text).items() if k[1] in names and placeholders(v) != specs.get(k))
        if gone or wrong:
            dropped += gone
            unmatched += [name if kind == 'string' else f'{name} ({kind})' for kind, name in wrong]
            text = prune(text, names, set(wrong))
            if not declared(text)[0]:
                os.remove(path)
                continue
            open(path, 'w', encoding='utf-8').write(text)
        have |= declared(text)[0] & names
    before = {}
    listed = subprocess.run(['git', 'ls-tree', '--name-only', f'{base}:{os.path.relpath(values)}'], capture_output=True, text=True).stdout
    for f in listed.split():
        if f.startswith('strings'):
            shown = subprocess.run(['git', 'show', f'{base}:{os.path.relpath(values)}/{f}'], capture_output=True, text=True).stdout
            before.update(english(shown))
    missing = sorted(names - have)
    changed = sorted({name for (kind, name), text in now.items() if name in have and before.get((kind, name), text) != text})
    print('### Portuguese\n')
    print(f'- Dropped for text the original removed: {len(dropped)}' + (f" ({', '.join(dropped)})" if dropped else ''))
    print(f'- Dropped as their placeholders changed, in English until translated again: {len(unmatched)}'
          + (f" ({', '.join(unmatched)})" if unmatched else ''))
    print(f'- New text still in English: {len(missing)}' + (f" ({', '.join(missing)})" if missing else ''))
    print(f'- English changed since the last sync, Portuguese to check: {len(changed)}' + (f" ({', '.join(changed)})" if changed else ''))


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])

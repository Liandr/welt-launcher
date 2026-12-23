#!/usr/bin/env python3
"""Check that every interface text of the launcher sources can be shown in each of its languages.

The sources are written in Russian. A text meant for the screen is passed to Lang (Lang.t, Lang.key, Lang.f,
Lang.in), which finds its English and Chinese wording in Translations.java by the Russian text itself.
This check reads the sources and the table and fails when:

  * a text passed to Lang has no row in the table (it would be shown in Russian in every language);
  * a row of the table is used by no source (a text was reworded or removed and its row was left behind);
  * a Russian text is written in a source without Lang, apart from the places listed in RUSSIAN_ONLY.
"""
import io
import os
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCES = ROOT / 'app/src/main/java/com/welt/launcher'
TABLE = SOURCES / 'Translations.java'

# Sources that keep plain Russian texts on purpose, with how many: a new one must go through Lang, or, when it
# belongs to one of these places, the number here is raised together with it.
RUSSIAN_ONLY = {
    'Lang.java': (1, 'the name of the Russian language, written in Russian in every language'),
    'DashboardView.java': (128, 'the screen of the first edition of the launcher, which the second one does not show'),
    'MainActivity.java': (58, 'the help and the windows of the first edition of the launcher'),
    'vehicle/VoiceVehicleCommands.java': (62, 'answers to the voice assistant, which speaks Russian'),
    'vehicle/VoiceVehicleControlService.java': (8, 'answers to the voice assistant, which speaks Russian'),
    'vehicle/VoiceClimateReadService.java': (1, 'answers to the voice assistant, which speaks Russian'),
}

CYRILLIC = re.compile('[Ѐ-ӿ]')
LITERAL = re.compile(r'"((?:[^"\\\n]|\\.)*)"')
THROUGH_LANG = re.compile(r'Lang\.(?:t|key|f)\(\s*$|Lang\.in\(\s*[^,()]+,\s*$')
ROW = re.compile(r'\{\s*"((?:[^"\\\n]|\\.)*)"\s*,\s*"((?:[^"\\\n]|\\.)*)"\s*,\s*"((?:[^"\\\n]|\\.)*)"\s*\}')


def code_lines(text):
    """Lines of a Java source that are code, with their numbers; comments are left out."""
    block = False
    for number, line in enumerate(text.replace('\r\n', '\n').split('\n'), 1):
        stripped = line.strip()
        if block:
            block = '*/' not in stripped
            continue
        if stripped.startswith('/*'):
            block = '*/' not in stripped
            continue
        if stripped.startswith('//') or stripped.startswith('*'):
            continue
        yield number, line


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    rows = [match.group(1) for match in ROW.finditer(io.open(TABLE, encoding='utf-8').read())]
    problems = []
    seen = set()
    for row in rows:
        if row in seen:
            problems.append('Translations.java: two rows for "%s"' % row)
        seen.add(row)
    table = set(rows)
    used = set()
    plain = {}
    texts = 0
    for folder, _, names in sorted(os.walk(SOURCES)):
        for name in sorted(names):
            path = Path(folder) / name
            if path.suffix != '.java' or path == TABLE:
                continue
            source = path.relative_to(SOURCES).as_posix()
            for number, line in code_lines(io.open(path, encoding='utf-8').read()):
                for match in LITERAL.finditer(line):
                    literal = match.group(1)
                    through_lang = THROUGH_LANG.search(line[:match.start()])
                    if through_lang:
                        texts += 1
                        used.add(literal)
                        if literal not in table:
                            problems.append('%s:%d: no row in Translations.java for "%s"' % (source, number, literal))
                    elif CYRILLIC.search(literal):
                        plain.setdefault(source, []).append((number, literal))
    for row in rows:
        if row not in used:
            problems.append('Translations.java: no source uses the row "%s"' % row)
    for source, found in sorted(plain.items()):
        allowed = RUSSIAN_ONLY.get(source, (0, ''))[0]
        if len(found) > allowed:
            problems.append('%s: %d Russian texts without Lang, %d expected; the last of them, line %d: "%s"'
                            % (source, len(found), allowed, found[-1][0], found[-1][1]))
    for source, (allowed, _) in sorted(RUSSIAN_ONLY.items()):
        if len(plain.get(source, [])) < allowed:
            problems.append('%s: %d Russian texts without Lang, %d listed in RUSSIAN_ONLY: lower the number there'
                            % (source, len(plain.get(source, [])), allowed))
    for problem in problems:
        print(problem)
    if problems:
        sys.exit('%d interface texts are not ready for every language' % len(problems))
    print('Interface texts: %d uses of %d texts, each with an English and a Chinese row; '
          '%d Russian-only texts in %d listed sources' % (texts, len(table), sum(len(found) for found in plain.values()),
                                                         len(plain)))


if __name__ == '__main__':
    main()

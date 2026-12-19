"""Converts the Java app's res/values*/strings.xml into src/i18n/<language>.json for the React Native app.
Run from react-native/: python3 scripts/strings-to-json.py"""
import glob, json, os, re
import xml.etree.ElementTree as ET

def clean(s):
    s = (s or '').strip()
    if len(s) >= 2 and s[0] == '"' and s[-1] == '"':
        s = s[1:-1]
    s = s.replace("\\'", "'").replace('\\"', '"').replace('\\n', '\n').replace('\\@', '@').replace('\\?', '?')
    # Android "%1$s" / "%1$d" / "%1$.1f" become "{1}"; the app formats numbers itself.
    return re.sub(r'%(\d)\$(?:\.\d)?[sdf]', r'{\1}', s)

out_dir = 'src/i18n'
for path in sorted(glob.glob('../res/values*/strings.xml')):
    folder = os.path.basename(os.path.dirname(path))
    lang = 'en' if folder == 'values' else folder.split('-', 1)[1]
    lang = {'in': 'id'}.get(lang, lang)
    d = {}
    for el in ET.parse(path).getroot():
        name = el.get('name')
        if el.tag == 'string':
            d[name] = clean(''.join(el.itertext()))
        elif el.tag == 'string-array':
            d[name] = [clean(''.join(i.itertext())) for i in el.findall('item')]
    with open(os.path.join(out_dir, lang + '.json'), 'w', encoding='utf-8') as f:
        json.dump(d, f, ensure_ascii=False, indent=1, sort_keys=True)
    print(lang, len(d))

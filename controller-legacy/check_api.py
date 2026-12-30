"""コンパイル結果が、指定した API レベルにないクラスやメソッドを参照していないか調べる。

使い方: check_api.py <api-versions.xml> <minApi> <javap> <classesDir>
"""
import pathlib
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

versions_xml, min_api, javap, classes_dir = sys.argv[1:5]
min_api = float(min_api)

platform = {}
for c in ET.parse(versions_xml).getroot().iter('class'):
    since = float(c.get('since', '1'))
    platform[c.get('name')] = {
        'since': since,
        'supers': [s.get('name') for s in c if s.tag in ('extends', 'implements')],
        'members': {m.get('name'): float(m.get('since', since))
                    for m in c if m.tag in ('method', 'field')},
    }

own_supers = {}
refs = set()
for path in pathlib.Path(classes_dir).rglob('*.class'):
    out = subprocess.run([javap, '-v', '-p', str(path)], check=True,
                         capture_output=True, text=True).stdout
    name = re.search(r'this_class: #\d+\s+// (\S+)', out).group(1)
    supers = re.findall(r'super_class: #\d+\s+// (\S+)', out)
    header = out.split('minor version')[0]
    for listed in re.findall(r' implements ([\w.$, ]+)', header):
        supers += [i.strip().replace('.', '/') for i in listed.split(',')]
    own_supers[name] = supers
    for kind, value in re.findall(
            r'= (Class|Methodref|InterfaceMethodref|Fieldref)\s+\S+\s+// (\S+)', out):
        refs.add((kind, value))


def found(owner, member):
    """継承元も含めて member が使える最も古い API レベルを返す。なければ None。"""
    if owner in own_supers:
        results = [found(s, member) for s in own_supers[owner]]
    else:
        info = platform.get(owner)
        if info is None:
            return None
        results = [found(s, member) for s in info['supers']]
        if member in info['members']:
            results.append(info['members'][member])
    results = [r for r in results if r is not None]
    return min(results) if results else None


problems = []
checked = 0
for kind, value in sorted(refs):
    if kind == 'Class':
        cls = value.strip('"').lstrip('[')
        if cls.startswith('L'):
            cls = cls[1:].rstrip(';')
        if cls.startswith(('android/', 'java/')):
            checked += 1
            if cls not in platform or platform[cls]['since'] > min_api:
                problems.append(cls)
        continue
    owner, rest = value.split('.', 1)
    owner = owner.strip('"')
    if owner.startswith('[') or (owner not in own_supers
                                 and not owner.startswith(('android/', 'java/'))):
        continue
    member, descriptor = rest.split(':', 1)
    member = member.strip('"')
    key = member if kind == 'Fieldref' else member + descriptor
    since = found(owner, key)
    checked += 1
    # 自分のクラスで定義したメンバーは継承元に見つからない
    if since is None and owner in own_supers:
        continue
    if since is None or since > min_api:
        problems.append('%s.%s (API %s)' % (owner, key, since))

if checked == 0:
    sys.exit('API check found nothing to check')
if problems:
    sys.exit('Not available on API %g:\n  %s' % (min_api, '\n  '.join(problems)))
print('API check OK: %d references exist on API %g' % (checked, min_api))

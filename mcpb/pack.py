#!/usr/bin/env python3
"""Packs the MCP server as an MCPB bundle, the form in which the official MCP Registry takes a server
written in Java: a zip with manifest.json at its root and the server jar, attached to the GitHub release.

    python3 mcpb/pack.py <version> <server jar> <output folder>

writes <output folder>/swing2mcp-<version>.mcpb, and <output folder>/server.json: the registry entry,
with the address the bundle has in the release of the tag v<version> and the bundle's SHA-256.

    python3 mcpb/pack.py --server-json <version> <bundle> <output folder>

writes only server.json, for a bundle that exists already. The registry compares the hash with the file
it downloads from the release, so the entry is made from that file, not from one packed again.

    python3 mcpb/pack.py --sha256 <file>

prints the SHA-256 of a file.

mcpb/manifest.json and server.json (at the root of the repository) are the templates: the version, the
tools, the address and the hash are filled in here. The tools are those of the jar itself (its
swing2mcp/tools.json), so a bundle made later for an older release lists what that release has; for a
jar that has no such list they come from the source tree. The same jar gives the same bundle, byte for
byte: the entries are stored uncompressed, in sorted order, with a fixed date.

Only the Python standard library is used.
"""
import hashlib
import json
import os
import re
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
TOOLS_IN_JAR = 'swing2mcp/tools.json'
TOOLS_IN_SOURCE = os.path.join(ROOT, 'mcp', 'src', 'main', 'resources', 'swing2mcp', 'tools.json')
TEMPLATE_VERSION = '0.0.0'


class Refused(Exception):
    pass


def check_version(version):
    if not re.fullmatch(r'\d+\.\d+\.\d+(-[0-9A-Za-z.-]+)?', version):
        raise Refused('not a version like 1.2.3 or 1.2.3-rc1: ' + version)


def read_json(path):
    with open(path, encoding='utf-8') as f:
        return json.load(f)


def as_text(data):
    return json.dumps(data, indent=2, ensure_ascii=False) + '\n'


def sha256(path):
    if not os.path.isfile(path):
        raise Refused('no such file: ' + path)
    digest = hashlib.sha256()
    with open(path, 'rb') as f:
        for block in iter(lambda: f.read(1 << 20), b''):
            digest.update(block)
    return digest.hexdigest()


def first_sentence(text):
    """What the bundle says about a tool: the first sentence of its description, 200 characters at most."""
    text = ' '.join(text.split())
    end = re.search(r'[.!?](?= |$)', text)
    sentence = text[:end.end()] if end else text
    if len(sentence) > 200:
        sentence = sentence[:197].rsplit(' ', 1)[0] + '...'
    return sentence


def read_tools(jar_path):
    """The tools of the server in this jar, as (list, where it was read from)."""
    if not os.path.isfile(jar_path):
        raise Refused('no such file: ' + jar_path)
    if not zipfile.is_zipfile(jar_path):
        raise Refused('not a jar: ' + jar_path)
    with zipfile.ZipFile(jar_path) as jar:
        names = jar.namelist()
        if 'META-INF/MANIFEST.MF' not in names:
            raise Refused('not a jar (no META-INF/MANIFEST.MF): ' + jar_path)
        if not re.search(rb'(?m)^Main-Class:', jar.read('META-INF/MANIFEST.MF')):
            raise Refused('not a jar that "java -jar" can start (no Main-Class): ' + jar_path)
        if TOOLS_IN_JAR in names:
            tools, source = json.loads(jar.read(TOOLS_IN_JAR).decode('utf-8')), 'the jar'
        else:
            tools, source = read_json(TOOLS_IN_SOURCE), 'the source tree (the jar has no %s)' % TOOLS_IN_JAR
    if not tools:
        raise Refused('no tools in ' + source)
    return [{'name': tool['name'], 'description': first_sentence(tool['description'])} for tool in tools], source


def write_bundle(path, entries):
    """A zip that depends on nothing but its contents: no clock, no platform, no compression library."""
    with zipfile.ZipFile(path, 'w', zipfile.ZIP_STORED) as bundle:
        for name in sorted(entries):
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.create_system = 3  # Unix, also when packed on Windows
            info.external_attr = 0o644 << 16
            bundle.writestr(info, entries[name])


def output_folder(out):
    if os.path.realpath(out) == os.path.realpath(ROOT):
        raise Refused('the output folder is the repository: server.json there is the template')
    os.makedirs(out, exist_ok=True)


def pack(version, jar_path, out):
    check_version(version)
    tools, source = read_tools(jar_path)
    output_folder(out)
    manifest = read_json(os.path.join(HERE, 'manifest.json'))
    manifest['version'] = version
    manifest['tools'] = tools
    with open(jar_path, 'rb') as f:
        jar = f.read()
    bundle = os.path.join(out, 'swing2mcp-%s.mcpb' % version)
    write_bundle(bundle, {'manifest.json': as_text(manifest).encode('utf-8'), manifest['server']['entry_point']: jar})
    print('packed %s: %d bytes, %d tools from %s' % (bundle, os.path.getsize(bundle), len(tools), source))
    return bundle


def server_json(version, bundle, out):
    """The registry entry for this bundle, which must be the one of this version."""
    check_version(version)
    digest = sha256(bundle)
    if not zipfile.is_zipfile(bundle):
        raise Refused('not a bundle: ' + bundle)
    with zipfile.ZipFile(bundle) as z:
        if 'manifest.json' not in z.namelist():
            raise Refused('not a bundle (no manifest.json): ' + bundle)
        packed = json.loads(z.read('manifest.json').decode('utf-8')).get('version')
    if packed != version:
        raise Refused('%s is the bundle of version %s, not of %s' % (bundle, packed, version))
    output_folder(out)
    entry = read_json(os.path.join(ROOT, 'server.json'))
    packages = entry['packages']
    if len(packages) != 1 or packages[0]['identifier'].count(TEMPLATE_VERSION) != 2:
        raise Refused('server.json: expected one package, with %s twice in its address' % TEMPLATE_VERSION)
    entry['version'] = version
    packages[0]['identifier'] = packages[0]['identifier'].replace(TEMPLATE_VERSION, version)
    packages[0]['fileSha256'] = digest
    path = os.path.join(out, 'server.json')
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        f.write(as_text(entry))
    print('wrote %s: %s, sha256 %s' % (path, packages[0]['identifier'], digest))


def main():
    args = sys.argv[1:]
    if len(args) == 2 and args[0] == '--sha256':
        print(sha256(args[1]))
    elif len(args) == 4 and args[0] == '--server-json':
        server_json(args[1], args[2], args[3])
    elif len(args) == 3 and not args[0].startswith('--'):
        server_json(args[0], pack(args[0], args[1], args[2]), args[2])
    else:
        sys.exit(__doc__)


if __name__ == '__main__':
    try:
        main()
    except Refused as e:
        sys.exit('mcpb/pack.py: ' + str(e))

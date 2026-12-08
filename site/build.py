#!/usr/bin/env python3
"""Builds the web site: site/index.html, and one page for each document below, made from the same
Markdown file that GitHub shows, in the look of the site.

    python3 site/build.py <output folder> [<git ref>]

Without a ref the documents are read from the work tree, to look at a change before it is committed.
The published site is built with the tag of the latest release: it describes what a user can install,
not what is on the main branch. A document that does not exist at that ref gets no page and no link.
index.html itself links to the documents on GitHub; in the built copy those links, and the bar, point
to the pages made here.

Only the Python standard library is used. The Markdown reader knows what our documents use (headings,
paragraphs, lists, tables, fenced code, notes, <details>) and stops with an error at anything else, so a
document cannot end up half-rendered on the site without anyone noticing.
"""
import html
import os
import re
import shutil
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
GITHUB = 'https://github.com/ibrahimcavdar/swing2mcp'
# where the site is served: for the sitemap and for the address each page names as its own
SITE = 'https://ibrahimcavdar.github.io/swing2mcp/'
# the site's icon as files: search engines and link previews do not take an icon written into the page
ICONS = ['favicon.svg', 'favicon.png']

# file under docs/, page on the site, name in the bar, description for search engines
PAGES = [
    ('usage.md', 'usage.html', 'Usage',
     'How to use swing2mcp: connecting to an open application, hot reload, Spring, options, and how actions behave.'),
    ('testing.md', 'testing.html', 'Writing tests',
     'Writing UI tests for Java Swing applications in plain Java with swing2mcp-test: no AI tool needed to run them.'),
]
# links of the documents that have a better target on the site than the file on GitHub
LINKS = {'../README.md#quick-start-maven-project': 'index.html#quick-start'}

DOC_CSS = '''
/* pages made from the documents */
.doc { max-width: 96ch; padding-top: 22px; }
.doc h1 { font-size: 28px; max-width: none; margin: 0 0 14px; }
.doc h2 { margin: 28px 0 10px; }
.doc h3 { font-size: 15px; margin: 18px 0 6px; }
.doc p { margin: 0 0 10px; }
.doc ul, .doc ol { margin: 0 0 10px; padding-left: 24px; }
.doc li { margin: 3px 0; }
.doc pre { margin: 0 0 12px; }
.doc code { background: var(--code); padding: 1px 4px; }
.doc pre code { background: none; padding: 0; }
.doc table { width: 100%; border-collapse: collapse; border: 1px solid var(--row); margin: 0 0 12px; }
.doc th { background: var(--sub); text-align: left; padding: 7px 8px; font-size: 13px; border-right: 1px solid #fff; }
.doc td { padding: 7px 8px; vertical-align: top; }
.doc tr:nth-child(even) td { background: var(--row); }
.doc .note { border-left: 4px solid var(--tab); background: var(--block); padding: 8px 12px; margin: 0 0 12px; }
.doc .note p { margin: 0; }
.doc details { border: 1px solid var(--line); background: var(--block); margin: 0 0 8px; padding: 6px 12px; }
.doc details[open] { padding-bottom: 2px; }
.doc summary { font-weight: bold; color: var(--head); cursor: pointer; }
.doc details[open] summary { margin-bottom: 8px; }
.doc .source { font-size: 12px; color: #4e4e4e; margin-top: 26px; }
@media (max-width: 820px) { .doc table { display: block; overflow-x: auto; } }
'''


class Unsupported(Exception):
    pass


def slug(heading):
    """The anchor GitHub gives a heading, so links written for GitHub work here too."""
    text = re.sub(r'[`*]', '', heading).strip().lower()
    text = re.sub(r'[^\w\- ]', '', text)
    return text.replace(' ', '-')


def link_target(url, doc):
    if url in LINKS:
        return LINKS[url]
    if re.match(r'^(https?:|mailto:|#)', url):
        return url
    path, _, anchor = url.partition('#')
    for source, page, _, _ in PAGES:
        if path == source:
            return page + ('#' + anchor if anchor else '')
    # another file of the repository: on GitHub
    resolved = os.path.normpath(os.path.join('docs', path)).replace('\\', '/')
    if resolved.startswith('..'):
        raise Unsupported('%s: link out of the repository: %s' % (doc, url))
    return '%s/blob/main/%s%s' % (GITHUB, resolved, '#' + anchor if anchor else '')


def inline(text, doc):
    """Markdown inside a line: code, links, bold, emphasis."""
    codes = []

    def keep(match):
        codes.append('<code>%s</code>' % html.escape(match.group(1), quote=False))
        return '\x00%d\x00' % (len(codes) - 1)

    text = re.sub(r'`([^`]+)`', keep, text)
    if '`' in text:
        raise Unsupported('%s: unmatched backtick in: %s' % (doc, text))
    text = html.escape(text, quote=False)
    text = text.replace('&lt;br/&gt;', '<br>').replace('&lt;br&gt;', '<br>')
    if '![' in text:
        raise Unsupported('%s: images are not supported: %s' % (doc, text))
    text = re.sub(r'\[([^\]]+)\]\(([^)\s]+)\)',
                  lambda m: '<a href="%s">%s</a>' % (html.escape(link_target(m.group(2), doc)), m.group(1)), text)
    text = re.sub(r'\*\*([^*]+)\*\*', r'<b>\1</b>', text)
    text = re.sub(r'(?<![\w*])\*([^*\s][^*]*)\*(?![\w*])', r'<i>\1</i>', text)
    return re.sub('\x00(\\d+)\x00', lambda m: codes[int(m.group(1))], text)


def cells(line):
    parts = re.split(r'(?<!\\)\|', line.strip())
    return [p.strip().replace('\\|', '|') for p in parts[1:-1]]


def sequence(lines):
    """A mermaid sequence diagram as a table of its messages: the site loads no scripts from elsewhere."""
    names = {}
    rows = []
    for line in lines:
        line = line.strip()
        who = re.match(r'(?:actor|participant) (\w+) as (.+)', line)
        if who:
            names[who.group(1)] = who.group(2)
            continue
        message = re.match(r'(\w+)--?>>(\w+): (.+)', line)
        if message:
            rows.append((names.get(message.group(1), message.group(1)), names.get(message.group(2), message.group(2)),
                         message.group(3)))
            continue
        note = re.match(r'Note over \w+: (.+)', line)
        if note:
            rows.append(('', '', note.group(1).replace('<br/>', ' ')))
            continue
        if line and line != 'sequenceDiagram':
            raise Unsupported('diagram line not understood: ' + line)
    out = ['<table>', '<tr><th>From</th><th>To</th><th>What</th></tr>']
    for a, b, what in rows:
        if a:
            out.append('<tr><td>%s</td><td>%s</td><td><code>%s</code></td></tr>'
                       % (html.escape(a), html.escape(b), html.escape(what, quote=False)))
        else:
            out.append('<tr><td colspan="3"><i>%s</i></td></tr>' % html.escape(what, quote=False))
    out.append('</table>')
    return out


def render(markdown, doc):
    """Returns (title, sections, html). sections: (anchor, text) of the second-level headings."""
    lines = markdown.replace('\r\n', '\n').split('\n')
    out = []
    title = None
    sections = []
    i = 0

    def paragraph_end(k):
        line = lines[k]
        return (not line.strip() or line.startswith(('#', '```', '|', '> ', '- ', '<details', '</details', '<summary'))
                or re.match(r'\d+\. ', line))

    while i < len(lines):
        line = lines[i]
        if not line.strip():
            i += 1
        elif line.startswith('```'):
            language = line[3:].strip()
            end = i + 1
            while end < len(lines) and not lines[end].startswith('```'):
                end += 1
            if end == len(lines):
                raise Unsupported('%s: code block without an end, line %d' % (doc, i + 1))
            body = lines[i + 1:end]
            if language == 'mermaid':
                out.extend(sequence(body))
            else:
                out.append('<pre><code>%s</code></pre>' % html.escape('\n'.join(body), quote=False))
            i = end + 1
        elif line.startswith('#'):
            marks, _, text = line.partition(' ')
            level = len(marks)
            if set(marks) != {'#'} or level > 3:
                raise Unsupported('%s: heading not supported, line %d: %s' % (doc, i + 1, line))
            if level == 1:
                if title is not None:
                    raise Unsupported('%s: a second title, line %d' % (doc, i + 1))
                title = re.sub(r'[`*]', '', text)
                out.append('<h1>%s</h1>' % inline(text, doc))
            else:
                if level == 2:
                    sections.append((slug(text), re.sub(r'[`*]', '', text)))
                out.append('<h%d id="%s">%s</h%d>' % (level, slug(text), inline(text, doc), level))
            i += 1
        elif line.startswith('|'):
            rows = []
            while i < len(lines) and lines[i].startswith('|'):
                rows.append(cells(lines[i]))
                i += 1
            if len(rows) < 2 or not all(re.match(r'^:?-+:?$', c) for c in rows[1]):
                raise Unsupported('%s: table without a header line before line %d' % (doc, i + 1))
            out.append('<table>')
            if any(rows[0]):
                out.append('<tr>%s</tr>' % ''.join('<th>%s</th>' % inline(c, doc) for c in rows[0]))
            for row in rows[2:]:
                out.append('<tr>%s</tr>' % ''.join('<td>%s</td>' % inline(c, doc) for c in row))
            out.append('</table>')
        elif line.startswith('> '):
            quote = []
            while i < len(lines) and lines[i].startswith('> '):
                quote.append(lines[i][2:])
                i += 1
            out.append('<div class="note"><p>%s</p></div>' % inline(' '.join(quote), doc))
        elif line.startswith('- ') or re.match(r'\d+\. ', line):
            ordered = not line.startswith('- ')
            start = r'\d+\. ' if ordered else r'- '
            items = []
            while i < len(lines) and re.match(start, lines[i]):
                item = [re.sub('^' + start, '', lines[i])]
                i += 1
                while i < len(lines) and lines[i].startswith('  ') and lines[i].strip():
                    if re.match(r'\s+(- |\d+\. |```)', lines[i]):
                        raise Unsupported('%s: a list inside a list or code inside a list, line %d' % (doc, i + 1))
                    item.append(lines[i].strip())
                    i += 1
                items.append(' '.join(item))
            tag = 'ol' if ordered else 'ul'
            out.append('<%s>%s</%s>' % (tag, ''.join('<li>%s</li>' % inline(x, doc) for x in items), tag))
        elif line.strip() in ('<details>', '</details>'):
            out.append(line.strip())
            i += 1
        elif re.match(r'^<summary>.*</summary>$', line.strip()):
            out.append('<summary>%s</summary>' % inline(line.strip()[9:-10], doc))
            i += 1
        elif line.startswith((' ', '<', '\t')):
            raise Unsupported('%s: not supported, line %d: %s' % (doc, i + 1, line))
        else:
            paragraph = [line]
            i += 1
            while i < len(lines) and not paragraph_end(i):
                paragraph.append(lines[i].strip())
                i += 1
            out.append('<p>%s</p>' % inline(' '.join(paragraph), doc))
    if title is None:
        raise Unsupported('%s: no title' % doc)
    return title, sections, out


def contents_list(body, sections):
    """The document's own list of contents (a list of links to its sections) goes: the bar under the title has it."""
    anchors = set('#' + anchor for anchor, _ in sections)
    for index, block in enumerate(body):
        if block.startswith('<ul>'):
            links = re.findall(r'<li><a href="([^"]+)">', block)
            if links and block.count('<li>') == len(links) and set(links) <= anchors:
                return body[:index] + body[index + 1:]
            break
    return body


def bar(index_html, current, pages):
    """The site's bar for a document page: the first page, then the documents."""
    about = re.search(r'<div class="about">[^<]*</div>', index_html).group(0)
    items = ['<li><a href="index.html">Overview</a></li>']
    for _, page, name, _ in pages:
        items.append('<li><a%s href="%s">%s</a></li>' % (' class="here"' if page == current else '', page, name))
    items.append('<li><a href="%s">GitHub</a></li>' % GITHUB)
    return '<nav class="bar" aria-label="Pages">\n    <ul>\n      %s\n    </ul>\n    %s\n  </nav>' % (
        '\n      '.join(items), about)


def read(source, ref):
    """The Markdown of a document, from the work tree or as it is at a git ref; None if it is not there."""
    if ref is None:
        path = os.path.join(ROOT, 'docs', source)
        if not os.path.exists(path):
            return None
        with open(path, encoding='utf-8') as f:
            return f.read()
    shown = subprocess.run(['git', '-C', ROOT, 'show', '%s:docs/%s' % (ref, source)], capture_output=True)
    return shown.stdout.decode('utf-8') if shown.returncode == 0 else None


def page(index_html, markdown, source, target, description, pages):
    title, sections, body = render(markdown, source)
    body = contents_list(body, sections)
    head = index_html[:index_html.index('</style>')]
    head = re.sub(r'<title>[^<]*</title>', '<title>%s - swing2mcp</title>' % html.escape(title), head)
    head = re.sub(r'<meta name="description" content="[^"]*">',
                  '<meta name="description" content="%s">' % html.escape(description), head)
    head = canonical(head, target)
    legal = re.search(r'<p class="legal">.*?</p>', index_html, re.S).group(0)
    subbar = ' | '.join('<a href="#%s">%s</a>' % (anchor, html.escape(text)) for anchor, text in sections)
    return '''%s%s</style>
</head>
<body>
<header>
  %s
  <div class="subbar">On this page: %s</div>
</header>

<main>
  <div class="doc">
%s
    <p class="source">This page is made from <a href="%s/blob/main/docs/%s">docs/%s</a> in the repository.</p>
  </div>
</main>

<footer>
  %s
  %s
</footer>
</body>
</html>
''' % (head, DOC_CSS, bar(index_html, target, pages), subbar, '\n'.join(body), GITHUB, source, source,
       bar(index_html, target, pages).replace('aria-label="Pages"', 'aria-label="Pages, repeated"'), legal)


def canonical(head, page):
    """Names the page's own address, so a search engine files copies and odd spellings under it."""
    if '<link rel="canonical"' in head:
        raise Unsupported('index.html: the canonical link is written by the build')
    return head.replace('<title>', '<link rel="canonical" href="%s%s">\n<title>' % (SITE, page), 1)


def sitemap(pages):
    urls = [SITE] + [SITE + page for _, page, _, _ in pages]
    return ('<?xml version="1.0" encoding="UTF-8"?>\n'
            '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n%s</urlset>\n'
            % ''.join('  <url><loc>%s</loc></url>\n' % url for url in urls))


def first_page(index_html, pages):
    """index.html with the documents in its bars, and its links to them on GitHub turned to the pages here."""
    github_item = '<li><a href="%s">GitHub</a></li>' % GITHUB
    if index_html.count(github_item) != 2:
        raise Unsupported('index.html: expected the GitHub link once in each of the two bars')
    tabs = ''.join('<li><a href="%s">%s</a></li>\n      ' % (page, name) for _, page, name, _ in pages)
    index_html = index_html.replace(github_item, tabs + github_item)
    for source, target, _, _ in pages:
        index_html = index_html.replace('%s/blob/main/docs/%s' % (GITHUB, source), target)
    return index_html


def main():
    if len(sys.argv) not in (2, 3):
        sys.exit(__doc__)
    out = sys.argv[1]
    ref = sys.argv[2] if len(sys.argv) == 3 else None
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(HERE, 'index.html'), encoding='utf-8') as f:
        index_html = f.read()
    texts = [(p, read(p[0], ref)) for p in PAGES]
    pages = [p for p, markdown in texts if markdown is not None]
    for (source, target, _, description), markdown in texts:
        if markdown is None:
            print('no page for', source, '(not in', ref + ')')
            continue
        with open(os.path.join(out, target), 'w', encoding='utf-8', newline='\n') as f:
            f.write(page(index_html, markdown, source, target, description, pages))
        print('built', target, 'from', ref or 'the work tree')
    with open(os.path.join(out, 'index.html'), 'w', encoding='utf-8', newline='\n') as f:
        f.write(canonical(first_page(index_html, pages), ''))
    with open(os.path.join(out, 'sitemap.xml'), 'w', encoding='utf-8', newline='\n') as f:
        f.write(sitemap(pages))
    for icon in ICONS:  # the pages name them in their head
        shutil.copyfile(os.path.join(HERE, icon), os.path.join(out, icon))


if __name__ == '__main__':
    try:
        main()
    except Unsupported as e:
        sys.exit('site/build.py: ' + str(e))

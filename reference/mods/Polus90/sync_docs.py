from pathlib import Path
import json
a=Path(__file__).parent
db=json.loads((a/'documents.json').read_text(encoding='utf-8'))
r=a/'src/main/resources/assets/polus90'
page=r/'index.html'
s=page.read_text(encoding='utf-8')
i=s.index('const docs=')+len('const docs=')
j=s.index(", el=document.createElement('dialog')",i)
assert all(row['id'] in db['documents'] for row in db['bindings'])
page.write_text(s[:i]+json.dumps(db['documents'],ensure_ascii=False).replace('<','\\u003c')+s[j:],encoding='utf-8')
(r/'sheets.tsv').write_text(''.join(row['id']+'\t'+'\t'.join(map(str,row['center']+row['size']))+'\n' for row in db['bindings']),encoding='utf-8')

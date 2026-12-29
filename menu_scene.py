"""Build the editable menu project once. Keep any later BDE edits in the output file."""
from pathlib import Path
import gzip,json,struct,uuid,sys
def load(path):
    data=gzip.decompress(path.read_bytes())
    assert data[:4]==b'PRJ2'
    pos=9
    parts={}
    for _ in range(struct.unpack_from('<I',data,5)[0]):
        size=struct.unpack_from('<H',data,pos)[0];pos+=2
        name=data[pos:pos+size].decode();pos+=size
        n=struct.unpack_from('<I',data,pos)[0];pos+=4
        parts[name]=data[pos:pos+n];pos+=n
    return parts
def nodes(n):
    yield n
    for c in n.get('children',[]):yield from nodes(c)
def encode(data):return json.dumps(data,ensure_ascii=False,separators=(',',':')).encode()
root=Path('run')
station=load(root/'levels/Severnaya-12.bdengine')
intro=load(root/'intro/Severnaya-12-Intro-v04.bdengine')
scene=json.loads(station['scene.json'])
r=scene[0]
r['name']='Северная-12 • Меню'
r['children']=[c for c in r['children'] if c['name'].startswith(('Фундамент','Стены','Крыша','Окна','Двери','Улица •','Освещение •','Экстерьер •'))]
lights=next(c for c in r['children'] if c['name'].startswith('Освещение'))
lights['children']=[n for n in lights['children'] if n['name'] in ('Крыльцо','Помещения','Коридор','Мастерская','Наружный свет','Сигнальные огни')]
r['children'].append(next(n for n in json.loads(intro['scene.json'])[0]['children'] if n['name'].startswith('УАЗ-452')))
routes={
 'home':[(0,42,3.10,13,-82,0,49)],
 'workshop':[(.90,39,4,19,-115,-6,57),(1.85,32,4.6,26.8,-153,-9,61),(2.65,24,3.05,28,-191,-5,62),(3.25,20.2,2.24,30,-181,-2,63),(4,20,2.09,35.8,-180,-4,63),(5,20,1.94,40.5,-166,-9,56)],
 'van':[(.85,43.6,2.52,12.4,-12,-2,58),(1.65,47,2.13,10.38,88,-2,60),(2.4,50.55,2.05,9.96,86,0,61),(3.25,53.49,2.26,10.48,43,-9,68)],
 'continue':[(.75,35,2.67,11.4,-98,-2,56),(1.6,29.52,2.48,10.26,-90,-2,61)]}
def uid(s):return str(uuid.uuid5(uuid.NAMESPACE_URL,'severnaya12/menu/'+s))
tracks=dict(isCollection=True,name='Меню • Камеры',uuid=uid('cameras'),transforms=[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1],children=[])
for route,keys in routes.items():
    for t,x,y,z,yaw,pitch,fov in keys:
        name=f'{route} • {t} s'
        tracks['children'].append(dict(isMarker=True,name=name,uuid=uid(name),x=x,y=y,z=z,rx=0,ry=0,rz=0,tag='customtag',editorColor='#ffad45',
            customProperties=dict(type='menu_camera',route=route,time=str(t),yaw=str(yaw),pitch=str(pitch),fov=str(fov))))
r['children'].append(tracks)
needed={n.get('itemState',{}).get('name','').removeprefix('custom:') for n in nodes(r) if n.get('isItemDisplay')}
manifest='custom-models/manifest.json'
assets={}
files={'scene.json':encode(scene),manifest:b''}
for src in station,intro:
    for asset in json.loads(src[manifest])['assets']:
        slug=asset['slug']
        if slug not in needed or slug in assets:continue
        assets[slug]=asset
        for path in [asset['modelPath']]+[t['path'] for t in asset['textures']]:files[path]=src[path]
files[manifest]=encode(dict(version=1,assets=list(assets.values())))
out=Path(sys.argv[1])
with gzip.open(out,'wb',compresslevel=3) as f:
    f.write(b'PRJ2\1'+struct.pack('<I',len(files)))
    for path,b in files.items():
        name=path.encode();f.write(struct.pack('<H',len(name))+name+struct.pack('<I',len(b))+b)
print(len(assets),'models',out.stat().st_size)

"""Annotate the furniture pass, keeping existing BDE geometry, transforms, UVs and IDs."""
import gzip,struct,json,math,uuid,sys,pathlib,collections
source,out=map(pathlib.Path,sys.argv[1:3])
d=gzip.decompress(source.read_bytes())
n=struct.unpack_from('<I',d,21)[0]
scene=json.loads(d[25:25+n])
count=collections.Counter()
def configure(q,action,**options):
    p=q.setdefault('customProperties',{})
    p.setdefault('id',q['uuid'])
    p.setdefault('type','furniture')
    p['interaction']=action
    p.update({k:str(v) for k,v in options.items()})
    count[action]+=1
def walk(q,room='',parent=''):
    name=q.get('name','')
    if 'Северная-12' in name or name.startswith('Интерьер'):room=name
    if q.get('isCollection'):
        p=q.get('customProperties',{})
        if name.startswith('02 • Кровать с'):
            configure(q,'bed',eyeX=24.14,eyeY=.965,eyeZ=17.36,lookZ=-1)
        elif name.startswith(('06 • Стул ','05 • Буковый стул','04 • Диван на три','05 • Кресло у','06 • Кресло у','Скамья • рейки','Лавка у торца','10 • Скамья и крючки','09 • Батарея и лавка','07 • Лавка для')) or name in ('Стул','Кресло'):
            front=-1 if name.startswith(('04 • Диван','05 • Кресло','06 • Кресло','09 • Батарея','07 • Лавка','10 • Скамья')) else 1
            if name.startswith('Скамья • рейки'):front=-1
            if name.startswith('Лавка у торца'):front=1
            configure(q,'seat',lookZ=front,seatHeight=.47)
        elif 'Прачечная' in room:
            if name.startswith('04 • Дверь кабины') or name=='Сиденье':configure(q,'hinge',amount=math.degrees(float(p['outputMax'])))
            if name in ('Цепочка','Рычаг'):configure(q,'flush',link='cistern')
            if name=='Кран':configure(q,'supply',link='cistern')
            if name.startswith('Кольцо и складка'):configure(q,'curtain',link='shower_curtain')
            if name.startswith(('Вентиль 1','Вентиль 2')) and '07 • Душ' in parent:configure(q,'tap',link='water_shower')
            if name.startswith('Смеситель'):configure(q,'tap',link='water_basin')
            if name in ('Кран 1','Кран 2'):configure(q,'supply',link='water'+name[-1])
            if name.startswith('05 • Фаянс'):
                if not any(c.get('customProperties',{}).get('id')=='cistern' for c in q['children']):
                    q['children'].append(dict(isMarker=True,name='Смыв',uuid=str(uuid.uuid5(uuid.NAMESPACE_URL,'s12/cistern')),x=0,y=.38,z=-.43,rx=0,ry=0,rz=0,tag='customtag',editorColor='#82cad8',customProperties=dict(type='emitter',effect='water',id='cistern',fall='.18',spray='flush')))
        if p.get('id') in ('kitchen_044','kitchen_045'):configure(q,'tap',link='sink_kitchen')
        if p.get('interaction')=='tap':p['supply']='water1' if name.endswith(('1','ХВС')) else 'water2'
    if q.get('isMarker'):
        p=q.get('customProperties',{})
        if p.get('id') in ('water_basin','sink_kitchen','water_shower'):
            p.update(fall={'water_basin':'.24','sink_kitchen':'.29','water_shower':'1.91'}[p['id']],spray='shower' if p['id']=='water_shower' else 'stream')
    for c in q.get('children',[]):walk(c,room,name)
walk(scene[0])
b=json.dumps(scene,ensure_ascii=False,separators=(',',':')).encode()
out.write_bytes(gzip.compress(d[:21]+struct.pack('<I',len(b))+b+d[25+n:],compresslevel=3,mtime=0))
print(count)

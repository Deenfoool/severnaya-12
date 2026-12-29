from pathlib import Path
import sys, shutil
root=Path(sys.argv[1])/'polus90'
app=root/'app'
app.mkdir(parents=True,exist_ok=True)
s=Path("embedded/index.html").read_text(encoding="utf-8")
s=s.replace("if(key==='close'){hide();return}","if(key==='__exit'){hide();return}")
s=s.replace("if(location.hash==='#docs')window.s12Open('library')",Path("embedded/field.js").read_text(encoding="utf-8"))
assert "window.receiveField" in s
s=s.replace('Esc · убрать','Esc · закрыть')
(app/'index.html').write_text(s,encoding="utf-8")
for k in ['PolusBridge.dll','WebView2Loader.dll','LICENSE.txt','NOTICE.txt']:
 src=Path("embedded")/k
 if k=='PolusBridge.dll' and not src.exists():src=Path('run/polus90')/k
 if src.resolve()!=(root/k).resolve():shutil.copy2(src,root/k)

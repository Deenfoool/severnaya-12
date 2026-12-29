package bdengine;

import com.google.gson.*;
import java.util.*;
import java.io.*;
import java.nio.file.*;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import static org.lwjgl.opengl.GL33C.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import static bdengine.BdeReader.*;

final class LevelData {
    static Path path(){return Minecraft.getInstance().gameDirectory.toPath().resolve("levels/Severnaya-12.bdengine");}
    static Vec3 transform(double[] m,double x,double y,double z){
        return new Vec3(x*m[0]+y*m[1]+z*m[2]+m[3],x*m[4]+y*m[5]+z*m[6]+m[7],x*m[8]+y*m[9]+z*m[10]+m[11]);
    }
    record Marker(String name,String type,Vec3 pos,JsonObject data,double[] parent,Scene.Group owner){
        String get(String k,String d){return string(data,k,d);}
        float number(String key,float d){
            float f=Float.parseFloat(get(key,Float.toString(d)));
            if(!Float.isFinite(f))throw new IllegalArgumentException(key);
            return f;
        }
        boolean enabled(String k,boolean d){return Boolean.parseBoolean(get(k,""+d));}
        Vector3f direction(boolean window){
            double x=number("dirX",0),y=number("dirY",window?0:-1),z=number("dirZ",window?1:0);
            var v=transform(parent,x,y,z).subtract(transform(parent,0,0,0));
            if(v.length()<.00001)throw new IllegalArgumentException("dir");
            return new Vector3f((float)v.x,(float)v.y,(float)v.z).normalize();
        }
        Vec3 world(){
            return owner.local(pos,-owner.progress);
        }
    }
    // The exported BDE file owns its painted textures, including reordered indices.
    final int width,height,count;
    final int[] left,top,colors;
    private final Tile[] bySkin;
    private final List<Tile> tiles;
    private static final class Tile {
        final int sourceWidth,sourceHeight;
        final boolean painted;
        final int x0,y0,w,h;
        byte[] image;
        int x,y,color;

        Tile(byte[] image,int sourceWidth,int sourceHeight,int x0,int y0,int w,int h,boolean painted){
            this.image=image;
            this.sourceWidth=sourceWidth;this.sourceHeight=sourceHeight;
            this.x0=x0;this.y0=y0;this.w=w;this.h=h;this.painted=painted;
        }
    }
    private record Crop(String digest,int x,int y,int w,int h){}
    private record Layout(int width,int height,int[] x,int[] y){
        long area(){return (long)width*height;}
    }
    record Cube(Vec3[] points,float[][] uv){}
    record Model(int skin,List<Cube> cubes){}
    final Map<String,Model> models=new HashMap<>();
    static final String[] faces={"east","west","up","down","south","north"};
    static Vec3 vector(JsonObject n,String key){
        var a=array(n,key);
        return new Vec3(a.get(0).getAsDouble(),a.get(1).getAsDouble(),a.get(2).getAsDouble());
    }
    static JsonObject json(Map<String,byte[]> files,String path)throws IOException{
        var bytes=files.get(path);
        if(bytes==null)throw new IOException("Missing model file "+path);
        return JsonParser.parseString(new String(bytes,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
    }
    static Cube cube(JsonObject el){
        Vec3 lo=vector(el,"from"),hi=vector(el,"to");
        var rot=obj(el,"rotation");
        float angle=(float)Math.toRadians(Double.parseDouble(string(rot,"angle","0")));
        var origin=angle==0?Vec3.ZERO:vector(rot,"origin");
        var matrix=new org.joml.Matrix3f();
        switch(string(rot,"axis","y")){
            case "x"->matrix.rotateX(angle);
            case "y"->matrix.rotateY(angle);
            case "z"->matrix.rotateZ(angle);
        }
        var pts=new Vec3[8];
        for(int k=0;k<8;k++){
            var p=new Vec3((k&4)>0?hi.x:lo.x,(k&2)>0?hi.y:lo.y,(k&1)>0?hi.z:lo.z);
            if(angle!=0){
                var v=matrix.transform(p.subtract(origin).toVector3f());
                p=origin.add(v.x,v.y,v.z);
            }
            pts[k]=p.subtract(8,8,8).scale(1./16.);
        }
        float[][] uv=new float[6][];
        for(int f=0;f<6;f++){
            var face=obj(obj(el,"faces"),faces[f]);
            var rect=array(face,"uv");
            if(rect.size()!=4)continue;
            uv[f]=new float[4];
            for(int j=0;j<4;j++)uv[f][j]=rect.get(j).getAsFloat()/16;
        }
        return new Cube(pts,uv);
    }
    LevelData(JsonObject root,Map<String,byte[]> files)throws IOException{
        var textures=array(obj(root,"refs"),"paintTextures");
        var manifest="custom-models/manifest.json";
        var assets=files.containsKey(manifest)?array(json(files,manifest),"assets"):new JsonArray();
        count=textures.size()+assets.size();
        if(count>12000)throw new IOException("Too many textures");
        tiles=new ArrayList<>();
        bySkin=new Tile[count];
        left=new int[count];top=new int[count];colors=new int[count];
        for(int i=0;i<textures.size();i++){
            String value=textures.get(i).getAsString();
            byte[] png=Base64.getDecoder().decode(value.substring(value.indexOf(',')+1));
            bySkin[i]=new Tile(png,64,64,0,0,64,64,true);
            tiles.add(bySkin[i]);
        }
        MessageDigest sha;
        try{sha=MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
        var unique=new HashMap<Crop,Tile>();
        var paths=new HashMap<String,String>();
        int cubes=0,index=textures.size();
        for(var e:assets){
            var a=e.getAsJsonObject();
            String slug=string(a,"slug","");
            var model=json(files,string(a,"modelPath",""));
            var elements=new ArrayList<Cube>();
            for(var el:array(model,"elements")){
                if(++cubes>180000)throw new IOException("Model element limit");
                elements.add(cube(el.getAsJsonObject()));
            }
            var texturesForModel=array(a,"textures");
            if(texturesForModel.size()!=1)throw new IOException("Expected one atlas for "+slug);
            String path=string(texturesForModel.get(0).getAsJsonObject(),"path","");
            byte[] png=files.get(path);
            if(png==null||png.length<24)throw new IOException("Missing texture "+slug);
            var buf=ByteBuffer.wrap(png);
            int w=buf.getInt(16),h=buf.getInt(20);
            if(w<1||h<1||w>4096||h>4096)throw new IOException("Invalid texture dimensions");
            int x0=w-1,y0=h-1,x1=1,y1=1;
            for(var cube:elements)for(var uv:cube.uv()){
                if(uv==null)continue;
                x0=Math.min(x0,lower(Math.min(uv[0],uv[2]),w));
                y0=Math.min(y0,lower(Math.min(uv[1],uv[3]),h));
                x1=Math.max(x1,upper(Math.max(uv[0],uv[2]),w));
                y1=Math.max(y1,upper(Math.max(uv[1],uv[3]),h));
            }
            String digest=paths.computeIfAbsent(path,key->HexFormat.of().formatHex(sha.digest(png)));
            var crop=new Crop(digest,x0,y0,Math.max(1,x1-x0),Math.max(1,y1-y0));
            Tile tile=unique.get(crop);
            if(tile==null){
                tile=new Tile(png,w,h,x0,y0,crop.w(),crop.h(),false);
                unique.put(crop,tile);
                tiles.add(tile);
            }
            bySkin[index]=tile;
            models.put("custom:"+slug,new Model(index++,elements));
        }
        tiles.sort(Comparator.comparingInt((Tile t)->t.h).reversed().thenComparingInt(t->-t.w));
        int max=16384;
        int widest=tiles.stream().mapToInt(t->t.w).max().orElse(1);
        Layout best=null;
        for(int candidate=Math.max(256,(widest+255)&~255);candidate<=max;candidate+=256){
            var layout=pack(candidate);
            if(layout.height()<=max&&(best==null||layout.area()<best.area()))best=layout;
        }
        if(best==null||best.area()>96L*1024*1024)throw new IOException("Native texture atlas exceeds GPU budget");
        width=best.width();height=best.height();
        for(int i=0;i<tiles.size();i++){
            tiles.get(i).x=best.x()[i];tiles.get(i).y=best.y()[i];
        }
        for(int i=0;i<count;i++){
            left[i]=bySkin[i].x;top[i]=bySkin[i].y;
        }
        System.out.println("S12 models="+models.size()+" atlas="+width+"x"+height);
    }

    private static int lower(float uv,int edge){
        return Math.max(0,Math.min(edge-1,(int)Math.floor(uv*edge)-1));
    }

    private static int upper(float uv,int edge){
        return Math.min(edge,Math.max(1,(int)Math.ceil(uv*edge)+1));
    }

    private Layout pack(int width){
        int[] x=new int[tiles.size()],y=new int[tiles.size()];
        var shelves=new ArrayList<int[]>();
        int bottom=0;
        for(int i=0;i<tiles.size();i++){
            var tile=tiles.get(i);
            int[] shelf=null;
            for(var candidate:shelves){
                if(candidate[0]+tile.w<=width
                        &&(shelf==null||candidate[0]>shelf[0]))shelf=candidate;
            }
            if(shelf==null){
                shelf=new int[]{0,bottom};
                shelves.add(shelf);
                bottom+=tile.h;
            }
            x[i]=shelf[0];y[i]=shelf[1];
            shelf[0]+=tile.w;
        }
        return new Layout(width,Math.max(1,bottom),x,y);
    }

    float modelU(int skin,float uv){
        Tile t=bySkin[skin];
        return (t.x+Math.max(.5f,Math.min(t.sourceWidth-.5f,uv*t.sourceWidth))-t.x0)/width;
    }

    float modelV(int skin,float uv){
        Tile t=bySkin[skin];
        return (t.y+Math.max(.5f,Math.min(t.sourceHeight-.5f,uv*t.sourceHeight))-t.y0)/height;
    }

    void upload()throws IOException{
        int max=glGetInteger(GL_MAX_TEXTURE_SIZE);
        if(width>max||height>max)throw new IOException("Native texture atlas "+width+"x"+height+" exceeds GL limit "+max);
        int row=glGetInteger(GL_UNPACK_ROW_LENGTH),sx=glGetInteger(GL_UNPACK_SKIP_PIXELS),sy=glGetInteger(GL_UNPACK_SKIP_ROWS);
        glPixelStorei(GL_UNPACK_ROW_LENGTH,0);glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);glPixelStorei(GL_UNPACK_SKIP_ROWS,0);
        try{
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGB8,width,height,0,GL_BGRA,GL_UNSIGNED_BYTE,0L);
            for(var tile:tiles)upload(tile);
            for(int i=0;i<count;i++)colors[i]=bySkin[i].color;
        }finally{
            glPixelStorei(GL_UNPACK_ROW_LENGTH,row);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS,sx);
            glPixelStorei(GL_UNPACK_SKIP_ROWS,sy);
        }
    }

    private static void upload(Tile t)throws IOException{
        try(var in=new javax.imageio.stream.MemoryCacheImageInputStream(new ByteArrayInputStream(t.image))){
            var reader=ImageIO.getImageReadersByFormatName("png").next();
            try{
                reader.setInput(in,true,true);
                int w=reader.getWidth(0),h=reader.getHeight(0);
                if(w>4096||h>4096)throw new IOException("Oversized PNG");
                var params=reader.getDefaultReadParam();
                if(!t.painted)params.setSourceRegion(new java.awt.Rectangle(t.x0,t.y0,t.w,t.h));
                else{
                    int step=Math.max(1,Math.min(w,h)/64);
                    params.setSourceSubsampling(step,step,0,0);
                }
                var img=reader.read(0,params);
                if(t.painted&&(img.getWidth()!=64||img.getHeight()!=64)){
                    var resized=new java.awt.image.BufferedImage(64,64,java.awt.image.BufferedImage.TYPE_INT_ARGB);
                    var graphics=resized.createGraphics();
                    try{graphics.drawImage(img,0,0,64,64,null);}
                    finally{graphics.dispose();}
                    img=resized;
                }
                int[] pixels=img.getRGB(0,0,t.w,t.h,null,0,t.w);
                glTexSubImage2D(GL_TEXTURE_2D,0,t.x,t.y,t.w,t.h,GL_BGRA,GL_UNSIGNED_BYTE,pixels);
                int red=0,green=0,blue=0,n=0;
                for(int y=0;y<t.h;y+=Math.max(1,t.h/24))for(int x=0;x<t.w;x+=Math.max(1,t.w/24)){
                    int c=pixels[y*t.w+x];
                    if((c>>>24)<100)continue;
                    red+=c>>16&255;green+=c>>8&255;blue+=c&255;n++;
                }
                t.color=n==0?0xff999999:0xff000000|(red/n<<16)|(green/n<<8)|blue/n;
                t.image=null;
            }finally{reader.dispose();}
        }
    }
}

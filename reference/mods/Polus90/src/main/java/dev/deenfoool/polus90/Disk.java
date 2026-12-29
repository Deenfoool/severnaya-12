package dev.deenfoool.polus90;

import com.cinemamod.mcef.MCEF;
import java.io.IOException;
import java.nio.file.*;
import org.cef.browser.*;
import org.cef.callback.CefQueryCallback;
import org.cef.handler.CefMessageRouterHandlerAdapter;
import static java.nio.file.StandardCopyOption.*;

final class Disk extends CefMessageRouterHandlerAdapter {
    private final Path file;
    private final CefMessageRouter router;
    private volatile CefBrowser owner;
    Disk(Path file) {
        this.file=file;
        router=CefMessageRouter.create(new CefMessageRouter.CefMessageRouterConfig("polusQuery","polusCancel"),this);
        MCEF.getClient().getHandle().addMessageRouter(router);
    }
    void attach(CefBrowser browser){owner=browser;}
    void close(){
        owner=null;
        MCEF.getClient().getHandle().removeMessageRouter(router);
        router.dispose();
    }
    @Override public synchronized boolean onQuery(CefBrowser client,CefFrame frame,long id,String request,boolean persistent,CefQueryCallback cb){
        if(client!=owner||!frame.isMain()||persistent||!frame.getURL().startsWith("file:"))return false;
        try{
            if(request.equals("read")){
                cb.success(Files.exists(file)?Files.readString(file):"");
            }else if(request.startsWith("write:{")&&request.endsWith("}")&&request.length()<5_000_000){
                Path temp=file.resolveSibling(file.getFileName()+".tmp");
                Files.writeString(temp,request.substring(6));
                try{Files.move(temp,file,REPLACE_EXISTING,ATOMIC_MOVE);}
                catch(AtomicMoveNotSupportedException ignored){Files.move(temp,file,REPLACE_EXISTING);}
                cb.success("ok");
            }else cb.failure(400,"Недопустимый размер записи");
        }catch(IOException ex){cb.failure(500,"Ошибка диска");}
        return true;
    }
}

package bdengine;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.*;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import static java.nio.charset.StandardCharsets.UTF_8;

/** WebView runs on its own thread. Only the game thread may commit a sheet. */
final class ReportPort implements AutoCloseable {
    private static final String ORIGIN="https://polus.example";
    private final HttpServer server;
    private final ArrayBlockingQueue<String> inbox=new ArrayBlockingQueue<>(1);
    final String url;
    ReportPort() throws IOException {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),2);
        String path="/"+UUID.randomUUID();
        url="http://127.0.0.1:"+server.getAddress().getPort()+path;
        server.createContext(path,e->{
            try{
                if(!ORIGIN.equals(e.getRequestHeaders().getFirst("Origin"))||!path.equals(e.getRequestURI().getPath())){
                    e.sendResponseHeaders(403,-1);return;
                }
                var headers=e.getResponseHeaders();
                headers.set("Access-Control-Allow-Origin",ORIGIN);
                headers.set("Access-Control-Allow-Methods","POST");
                headers.set("Access-Control-Allow-Private-Network","true");
                if(e.getRequestMethod().equals("OPTIONS")){e.sendResponseHeaders(204,-1);return;}
                if(!e.getRequestMethod().equals("POST")){e.sendResponseHeaders(405,-1);return;}
                byte[] body=e.getRequestBody().readNBytes(1025);
                e.sendResponseHeaders(body.length<=1024&&inbox.offer(new String(body,UTF_8))?202:409,-1);
            }finally{e.close();}
        });
        server.start();
    }
    String poll(){return inbox.poll();}
    public void close(){server.stop(0);}
}

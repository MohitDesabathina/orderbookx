package book;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import com.sun.net.httpserver.*;
import static book.Book.*;

public class Main {
    static Command parse(String line){
        String[] f=line.trim().split("\\s+");
        if(f.length!=7 || !Set.of("BUY","SELL").contains(f[3]))throw new IllegalArgumentException();
        return new Command(Long.parseLong(f[0]),Integer.parseInt(f[1]),Type.valueOf(f[2]),f[3].equals("BUY"),
                           Integer.parseInt(f[4]),Integer.parseInt(f[5]),Integer.parseInt(f[6]));
    }
    static String levels(List<Level> levels){
        return levels.stream().map(l->"["+l.price()+","+l.visible()+"]").collect(Collectors.joining(",","[","]"));
    }
    static String json(Journal j){
        synchronized(j){
            View v=j.view();
            String audit=j.audit().stream().map(ExecutionAudit.Entry::json)
                .collect(Collectors.joining(",","[","]"));
            return "{\"next\":"+j.next()+",\"suggested\":"+j.suggestedId()+",\"last\":"+v.last()+",\"stops\":"+v.stops()+
                ",\"bids\":"+levels(v.bids())+",\"asks\":"+levels(v.asks())+
                ",\"revision\":"+(j.next()-1)+","+ExecutionAudit.depth(v).jsonFields()+
                ",\"audit\":"+audit+"}";
        }
    }
    static void reply(HttpExchange x,int code,String type,String text)throws IOException{
        var bytes=text.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type",type+"; charset=UTF-8");
        x.getResponseHeaders().set("Cache-Control","no-store");
        x.getResponseHeaders().set("X-Frame-Options","DENY");
        x.sendResponseHeaders(code,bytes.length);
        x.getResponseBody().write(bytes);
    }
    static void serve(HttpExchange x,Journal j,String html)throws IOException{
        try(x){
            String host="127.0.0.1:"+x.getLocalAddress().getPort();
            if(!host.equals(x.getRequestHeaders().getFirst("Host"))){
                reply(x,403,"text/plain","Loopback only");return;
            }
            switch(x.getRequestMethod()+" "+x.getRequestURI().getPath()){
                case "GET /" -> reply(x,200,"text/html",html);
                case "GET /depth" -> reply(x,200,"application/json",json(j));
                case "POST /order" -> {
                    if(!"local".equals(x.getRequestHeaders().getFirst("X-Book"))){
                        reply(x,403,"text/plain","Missing local header");return;
                    }
                    byte[] body=x.getRequestBody().readNBytes(201);
                    if(body.length>200){reply(x,413,"text/plain","Too long");return;}
                    String result;
                    try{
                        var command=parse(new String(body,StandardCharsets.US_ASCII));
                        var revisions=x.getRequestHeaders().getOrDefault("X-Revision",List.of());
                        if(revisions.size()>1)throw new IllegalArgumentException();
                        Long expected=revisions.isEmpty()?null:Long.valueOf(revisions.getFirst());
                        var r=j.submit(command,expected);
                        result=r.outcome()+" | "+r.trades().size()+" fills, "+
                               r.trades().stream().mapToLong(Fill::lots).sum()+" lots";
                    }catch(Journal.Stale e){reply(x,409,"text/plain","Depth changed. Refresh and review order.");return;}
                    catch(Journal.RetryConflict e){reply(x,409,"text/plain",e.getMessage());return;}
                    catch(IllegalArgumentException e){reply(x,400,"text/plain","Check order fields");return;}
                    catch(IOException e){reply(x,503,"text/plain","Storage failure. Reopen and verify.");return;}
                    reply(x,200,"text/plain",result);
                }
                default -> reply(x,404,"text/plain","Unknown path");
            }
        }
    }
    static void recover(Path original,Path destination)throws IOException{
        try(var input=FileChannel.open(original,StandardOpenOption.READ);
            var lock=input.tryLock(0,Long.MAX_VALUE,true)){
            if(lock==null)throw new IOException("Journal in use");
            try(var output=Files.newOutputStream(destination,StandardOpenOption.CREATE_NEW)){
                var bytes=java.nio.ByteBuffer.allocate(Journal.SIZE);
                long seq=1;
                while(input.size()-input.position()>=Journal.SIZE){
                    bytes.clear();
                    while(bytes.hasRemaining())if(input.read(bytes)<0)throw new EOFException();
                    Journal.decode(bytes.array(),seq++);
                    output.write(bytes.array());
                }
                System.out.println("Copied "+(seq-1)+" validated frames. Tail bytes excluded: "+(input.size()-input.position()));
            }
        }
    }
    public static void main(String[] args)throws Exception{
        Path runtime=Files.createDirectories(Path.of(".runtime"));
        String probe=System.getenv().getOrDefault("BOOK_PROBE","");
        if(!probe.isEmpty()&&!probe.matches("[a-f0-9]{32}"))throw new IllegalArgumentException();
        Path file=runtime.resolve(probe+"orders.bin");
        if(args.length==1 && args[0].equals("recover")){
            recover(file,runtime.resolve("recovered-"+UUID.randomUUID()+".bin"));return;
        }
        try(var j=new Journal(file)){
            if(args.length==1 && args[0].equals("cli")){
                var sc=new Scanner(System.in);
                while(sc.hasNextLine()){
                    var line=sc.nextLine();
                    if(line.equals("depth")) System.out.println(json(j));
                    else try{System.out.println(j.submit(parse(line)));}
                    catch(Journal.RetryConflict e){System.out.println(e.getMessage());}
                    catch(IllegalArgumentException e){System.out.println("Invalid command");}
                }
                return;
            }
            String html;
            try(var src=Main.class.getResourceAsStream("/index.html")){
                html=new String(src.readAllBytes(),StandardCharsets.UTF_8);
            }
            var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),32);
            try(var pool=Executors.newFixedThreadPool(4)){
                server.setExecutor(pool);
                server.createContext("/",x->serve(x,j,html));
                server.start();
                System.out.println("OrderBookX http://127.0.0.1:"+server.getAddress().getPort());
                try{
                    if(probe.isEmpty())new CountDownLatch(1).await();
                    else {
                        String marker=System.getenv("BOOK_PROBE_STOP");
                        if(!marker.matches("[a-f0-9]{32}"))throw new IllegalArgumentException();
                        for(int i=0;i<900 && !Files.exists(runtime.resolve(marker+".stop"));i++) Thread.sleep(100);
                    }
                }finally{server.stop(1);}
            }
        }
    }
}

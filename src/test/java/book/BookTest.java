package book;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static book.Book.*;
import static book.Book.Type.*;

class BookTest {
    Book b=new Book();
    Command sell(long id,int px,int n){return new Command(id,1,LIMIT,false,px,n,0);}
    Command buy(long id,Type t,int px,int n){return new Command(id,2,t,true,px,n,0);}
    Path journal()throws IOException{return Files.createTempFile(Path.of("target"),"journal",".bin");}
    @Test void priceTime(){
        b.apply(sell(1,102,5));b.apply(sell(2,101,3));b.apply(sell(3,101,2));
        assertEquals(List.of(new Fill(2,4,101,3),new Fill(3,4,101,2),new Fill(1,4,102,1)),
            b.apply(buy(4,MARKET,0,6)).trades());
        assertEquals(4,b.restingLots());
        assertTrue(b.apply(buy(5,IOC,101,8)).trades().isEmpty());
        assertTrue(b.view().bids().isEmpty());
    }
    @Test void replenish(){
        b.apply(new Command(1,1,ICEBERG,false,100,7,2));b.apply(sell(2,100,1));
        assertEquals(3,b.view().asks().getFirst().visible());
        assertEquals(List.of(1L,2L,1L),b.apply(buy(3,FOK,100,5)).trades().stream().map(Fill::maker).toList());
        assertEquals(3,b.restingLots());
    }
    @Test void atomicSelf(){
        b.apply(new Command(1,1,ICEBERG,false,100,7,2));
        b.apply(new Command(2,2,LIMIT,false,100,1,0));
        assertTrue(b.apply(buy(3,FOK,100,3)).trades().isEmpty());
        assertEquals(8,b.restingLots());
        assertEquals("self trade prevented",b.apply(buy(4,MARKET,0,3)).outcome());
        assertEquals(6,b.restingLots());
    }
    @Test void stop(){
        b.apply(buy(1,STOP,101,2));
        b.apply(sell(2,101,1));b.apply(sell(3,102,3));
        assertEquals(List.of(new Fill(2,4,101,1),new Fill(3,1,102,2)),b.apply(buy(4,IOC,101,1)).trades());
        assertEquals(0,b.view().stops());
    }
    @Test void cancel(){
        var c=sell(1,10,2);b.apply(c);
        b.apply(new Command(1,2,CANCEL,false,0,0,0));
        assertEquals(2,b.restingLots());
        b.apply(new Command(1,1,CANCEL,false,0,0,0));
        assertEquals("duplicate",b.apply(c).outcome());
        assertEquals(0,b.restingLots());
    }
    @Test void conservation(){
        var random=new Random(37);
        long lots=0;
        for(int i=1;i<=5000;i++){
            boolean side=random.nextBoolean();
            int size=random.nextInt(50)+1;
            var result=b.apply(new Command(i,side?1:2,LIMIT,side,95+random.nextInt(11),size,0));
            lots+=size;
            for(var trade:result.trades())lots-=2L*trade.lots();
            assertEquals(lots,b.restingLots());
        }
    }
    @Test void protocol()throws Exception{
        var cmd=sell(1,90,20);
        var bytes=Journal.encode(cmd,1);
        assertEquals(cmd,Journal.decode(bytes,1));
        assertThrows(IOException.class,()->Journal.decode(bytes,2));
        assertThrows(IllegalArgumentException.class,()->buy(2,MARKET,10,1));
        for(int i=0;i<bytes.length;i++){
            byte[] bad=bytes.clone();bad[i]^=1;
            assertThrows(IOException.class,()->Journal.decode(bad,1));
        }
    }
    @Test void replay()throws Exception{
        Path p=journal();
        View before;
        try(var j=new Journal(p)){
            j.submit(sell(1,10,10));j.submit(buy(2,IOC,10,2));
            assertThrows(java.nio.channels.OverlappingFileLockException.class,()->new Journal(p));
            before=j.view();
        }
        try(var j=new Journal(p)){
            assertEquals(before,j.view());
            assertEquals(8,j.submit(buy(3,MARKET,0,10)).trades().getFirst().lots());
        }
        Files.write(p,new byte[]{1},StandardOpenOption.APPEND);
        long size=Files.size(p);
        assertThrows(IOException.class,()->new Journal(p));
        assertEquals(size,Files.size(p));
    }
    @Test void concurrent()throws Exception{
        Path p=journal();
        try(var j=new Journal(p); var pool=Executors.newFixedThreadPool(4)){
            List<Future<Result>> results=new ArrayList<>();
            for(int i=1;i<=24;i++){
                var c=sell(i,100,1);
                results.add(pool.submit(()->j.submit(c)));
            }
            for(var f:results)assertEquals("resting",f.get().outcome());
        }
        try(var j=new Journal(p)){assertEquals(24,j.view().asks().getFirst().visible());}
    }
    @Test void recovery()throws Exception{
        Path src=journal(),out=src.resolveSibling(src.getFileName()+".copy");
        try(var j=new Journal(src)){
            j.submit(sell(2,100,1));assertEquals(1,j.suggestedId());
            j.submit(sell(1,100,1));assertEquals(3,j.suggestedId());
        }
        Files.write(src,new byte[]{1,2,3},StandardOpenOption.APPEND);
        Main.recover(src,out);
        assertEquals(91,Files.size(src));
        try(var j=new Journal(out)){assertEquals(2,j.view().asks().getFirst().visible());}
    }
    @Test void writerExit()throws Exception{
        Path src=journal();
        var proc=new ProcessBuilder(ProcessHandle.current().info().command().orElseThrow(),
            "-cp",System.getProperty("java.class.path"),"book.BookTest",src.toString()).inheritIO().start();
        assertTrue(proc.waitFor(20,TimeUnit.SECONDS));
        assertEquals(73,proc.exitValue());
        try(var j=new Journal(src)){assertEquals(7,j.view().asks().getFirst().visible());}
    }
    public static void main(String[] args)throws Exception{
        var j=new Journal(Path.of(args[0]));
        j.submit(new Command(1,1,Type.LIMIT,false,100,7,0));
        Runtime.getRuntime().halt(73);
    }

    @Test void rejectedFillOrKillPreservesIcebergQueue() {
        b.apply(new Command(1, 1, ICEBERG, false, 100, 4, 2));
        b.apply(sell(2, 100, 1));
        b.apply(sell(3, 101, 1));
        var before = b.view();
        var rejected = b.apply(buy(4, FOK, 100, 6));
        assertEquals("unfilled", rejected.outcome());
        assertTrue(rejected.trades().isEmpty());
        assertEquals(before, b.view());
        assertEquals(6, b.restingLots());

        var accepted = b.apply(buy(5, FOK, 100, 5));
        assertEquals(List.of(new Fill(1, 5, 100, 2), new Fill(2, 5, 100, 1),
                new Fill(1, 5, 100, 2)), accepted.trades());
        assertEquals(1, b.restingLots());
    }
}

package book;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static book.Book.*;
import static book.Book.Type.*;
import static org.junit.jupiter.api.Assertions.*;

class ExecutionAuditTest {
    @TempDir Path root;
    Path file(){return root.resolve("orders.bin");}
    Command ask(long id,int px,int n){return new Command(id,1,LIMIT,false,px,n,0);}

    @Test void reconstructsCommandAndSecondaryStopFills()throws Exception{
        String before;
        try(var j=new Journal(file())){
            j.submit(new Command(1,3,STOP,true,100,4,0));
            j.submit(ask(2,100,1));
            j.submit(ask(3,102,2));
            j.submit(ask(4,105,3));
            j.submit(new Command(5,2,MARKET,true,0,2,0),4L);
            var e=j.audit().getFirst();
            assertEquals(2,e.directLots());
            assertEquals(4,e.triggeredLots());
            assertEquals(101,e.directVwap().doubleValue());
            assertEquals(104.25,e.triggeredVwap().doubleValue());
            assertEquals(List.of(5L,5L,1L,1L),e.fills().stream().map(Fill::taker).toList());
            assertEquals(4,e.fillCount());
            assertNull(ExecutionAudit.depth(j.view()).imbalance());
            before=Main.json(j);
        }
        try(var j=new Journal(file())){assertEquals(before,Main.json(j));}
    }

    @Test void staleRaceAppendsOnlyOneFrame()throws Exception{
        try(var j=new Journal(file());var pool=Executors.newFixedThreadPool(4)){
            List<Future<Boolean>> results=new ArrayList<>();
            for(int i=1;i<=12;i++){
                var command=ask(i,100,2);
                results.add(pool.submit(()->{
                    try{j.submit(command,0L);return true;}
                    catch(Journal.Stale expected){return false;}
                }));
            }
            int successes=0;
            for(var result:results)if(result.get())successes++;
            assertEquals(1,successes);
            assertEquals(Journal.SIZE,Files.size(file()));
            assertEquals(1,j.audit().size());
            assertThrows(IllegalArgumentException.class,()->j.submit(ask(14,100,1),-1L));
            assertEquals(2,j.next());
        }
    }

    

    
}

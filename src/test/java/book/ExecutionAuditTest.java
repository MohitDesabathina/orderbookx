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

    @Test void failedFillOrKillRetryCannotTradeAgainstNewLiquidity()throws Exception{
        var order=new Command(1,2,FOK,true,100,2,0);
        try(var j=new Journal(file())){
            assertEquals("unfilled",j.submit(order,0L).outcome());
            j.submit(ask(2,100,2));
        }
        try(var j=new Journal(file())){
            var before=Main.json(j);
            assertEquals(new Result(List.of(),"unfilled"),j.submit(order,0L));
            assertThrows(Journal.RetryConflict.class,()->j.submit(new Command(1,2,FOK,true,100,1,0)));
            assertEquals(before,Main.json(j));
            assertEquals(2L*Journal.SIZE,Files.size(file()));
            var filled=new Command(3,2,FOK,true,100,2,0);
            var result=j.submit(filled);
            assertEquals(1,result.trades().size());
            assertEquals(result,j.submit(filled));
            assertEquals(4,j.next());
        }
    }

    @Test void truncatedOrExpiredResultsNeverReexecute()throws Exception{
        try(var j=new Journal(file())){
            for(int i=1;i<=101;i++)j.submit(ask(i,100,1));
            assertThrows(Journal.RetryConflict.class,()->j.submit(ask(1,100,1)));
            var sweep=new Command(102,2,MARKET,true,0,21,0);
            assertEquals(21,j.submit(sweep).trades().size());
            assertThrows(Journal.RetryConflict.class,()->j.submit(sweep));
            assertEquals(103,j.next());
            assertEquals("cancelled",j.submit(new Command(22,1,CANCEL,false,0,0,0)).outcome());
        }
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

    @Test void visibleDepthAndBoundedReplay()throws Exception{
        String expected;
        try(var j=new Journal(file())){
            for(int i=1;i<=101;i++)j.submit(ask(i,100+i,1));
            j.submit(new Command(102,2,ICEBERG,true,99,1000,5));
            var depth=ExecutionAudit.depth(j.view());
            assertEquals(5,depth.bidLots());
            assertEquals(20,depth.askLots());
            assertEquals(2,depth.spread());
            assertEquals(100.,depth.midpoint());
            assertEquals(-.6,depth.imbalance());
            j.submit(new Command(103,3,MARKET,true,0,101,0));
            var e=j.audit().getFirst();
            assertEquals(101,e.fillCount());
            assertEquals(101,e.directLots());
            assertEquals(151,e.directVwap().doubleValue());
            assertEquals(20,e.fills().size());
            assertEquals(100,j.audit().size());
            assertEquals(4,j.audit().getLast().seq());
            assertNull(ExecutionAudit.depth(j.view()).spread());
            expected=Main.json(j);
        }
        try(var j=new Journal(file())){assertEquals(expected,Main.json(j));}
    }

    @Test void aggregateTickLotsCanExceedSignedLong(){
        var fills=IntStream.range(0,10000).mapToObj(i->new Fill(i+1,20000+i,1_000_000_000,1_000_000)).toList();
        var audit=new ExecutionAudit();
        audit.append(1,ask(40000,10,1),new Result(fills,"resting"));
        var e=audit.entries().getFirst();
        assertEquals(10_000_000_000L,e.triggeredLots());
        assertEquals(1_000_000_000.,e.triggeredVwap().doubleValue());
        assertNull(e.directVwap());
    }
}

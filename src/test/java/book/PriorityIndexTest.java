package book;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static book.Book.*;
import static book.Book.Type.*;

class PriorityIndexTest {
    private static Command cancel(long id, int owner) {
        return new Command(id,owner,CANCEL,false,0,0,0);
    }

    @Test void mixedThresholdsMatchLinearArrivalScan() {
        Random rng=new Random(3701);
        for(int trial=0;trial<100;trial++){
            Book book=new Book();
            List<Command> live=new ArrayList<>();
            for(int id=100;id>0;id--){
                Command c=new Command(id,3,STOP,rng.nextBoolean(),95+rng.nextInt(11),1,0);
                assertEquals("armed",book.apply(c).outcome());
                assertEquals("not open for owner",book.apply(cancel(id,2)).outcome());
                if(rng.nextInt(4)==0) assertEquals("cancelled",book.apply(cancel(id,3)).outcome());
                else live.add(c);
            }
            book.apply(new Command(101,1,LIMIT,true,99,200,0));
            book.apply(new Command(102,1,LIMIT,false,100,201,0));
            List<Fill> expected=new ArrayList<>();
            expected.add(new Fill(102,103,100,1));
            // First trade at 100 crosses thresholds on both sides. A triggered
            // sell moves to 99, adding newly eligible stops to the FIFO tail.
            ArrayDeque<Command> pending=new ArrayDeque<>();
            int last=100;
            while(true){
                for(var it=live.iterator();it.hasNext();){
                    Command stop=it.next();
                    if(stop.buy()?last>=stop.price():last<=stop.price()){
                        pending.addLast(stop);
                        it.remove();
                    }
                }
                if(pending.isEmpty())break;
                Command next=pending.removeFirst();
                last=next.buy()?100:99;
                expected.add(new Fill(next.buy()?102:101,next.id(),last,1));
            }
            var result=book.apply(new Command(103,2,MARKET,true,0,1,0));
            assertEquals(expected,result.trades());
            assertEquals(last,book.view().last());
            assertEquals(live.size(),book.view().stops());
            for(Command stop:live)assertEquals("cancelled",book.apply(cancel(stop.id(),3)).outcome());
            assertEquals(0,book.view().stops());
            assertEquals(401-expected.size(),book.restingLots());
        }
    }

    @Test void replenishmentAndCancelFollowSliceQueue() {
        Random rng=new Random(3702);
        for(int trial=0;trial<80;trial++){
            Book book=new Book();
            List<Command> queue=new ArrayList<>();
            int[] left=new int[61];
            for(int id=1;id<=60;id++){
                int lots=1+rng.nextInt(12);
                Command c=new Command(id,id==40?2:1,ICEBERG,false,100,lots,1+rng.nextInt(lots));
                book.apply(c);
                queue.add(c);
                left[id]=lots;
            }
            for(int i=0;i<16;i++){
                int index=rng.nextInt(queue.size());
                if(queue.get(index).owner()==2)continue;
                Command removed=queue.remove(index);
                assertEquals("cancelled",book.apply(cancel(removed.id(),1)).outcome());
            }
            var before=book.view();
            assertEquals("unfilled",book.apply(new Command(61,2,FOK,true,100,1000,0)).outcome());
            assertEquals(before,book.view());
            for(int taker=62;taker<=63;taker++){
                List<Fill> expected=new ArrayList<>();
                int owner=taker==62?2:3;
                while(!queue.isEmpty() && queue.getFirst().owner()!=owner){
                    Command c=queue.removeFirst();
                    int id=(int)c.id();
                    int size=Math.min(left[id],c.peak());
                    expected.add(new Fill(id,taker,100,size));
                    left[id]-=size;
                    if(left[id]>0) queue.addLast(c);
                }
                var result=book.apply(new Command(taker,owner,MARKET,true,0,1000,0));
                assertEquals(expected,result.trades());
                assertEquals(owner==2?"self trade prevented":"remainder expired",result.outcome());
                assertEquals(queue.stream().mapToLong(c->left[(int)c.id()]).sum(),book.restingLots());
            }
        }
    }
}


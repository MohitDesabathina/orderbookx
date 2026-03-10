package book;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.*;
import static book.Book.*;

/** Derived only from committed frames. Keep exact totals even when fill detail is truncated. */
final class ExecutionAudit {
    static final int HISTORY=100, DETAIL=20;
    private final Deque<Entry> recent=new ArrayDeque<>(HISTORY);

    // One cascade may cross more tick-lots than a signed long can hold.
    private static final class Volume {
        long lots;
        BigInteger value=BigInteger.ZERO;
        void add(Fill f){
            lots=Math.addExact(lots,f.lots());
            value=value.add(BigInteger.valueOf((long)f.ticks()*f.lots()));
        }
        BigDecimal vwap(){
            return lots==0?null:new BigDecimal(value).divide(BigDecimal.valueOf(lots),MathContext.DECIMAL64);
        }
    }
    record Entry(long seq, Command command, String outcome, int fillCount, long directLots,
                 long triggeredLots, BigDecimal directVwap, BigDecimal triggeredVwap, List<Fill> fills){
        String json(){
            // Outcome strings are fixed messages from Book. No client-provided text is echoed.
            var c=command;
            var detail=new StringJoiner(",","[","]");
            for(var f:fills)detail.add("{\"maker\":"+f.maker()+",\"taker\":"+f.taker()+
                ",\"ticks\":"+f.ticks()+",\"lots\":"+f.lots()+"}");
            return "{\"seq\":"+seq+",\"id\":"+c.id()+",\"owner\":"+c.owner()+
                ",\"type\":\""+c.type()+"\",\"buy\":"+c.buy()+",\"price\":"+c.price()+
                ",\"qty\":"+c.qty()+",\"peak\":"+c.peak()+",\"outcome\":\""+outcome+
                "\",\"fillCount\":"+fillCount+",\"directLots\":"+directLots+
                ",\"triggeredLots\":"+triggeredLots+",\"directVwap\":"+directVwap+
                ",\"triggeredVwap\":"+triggeredVwap+",\"fills\":"+detail+"}";
        }
    }
    void append(long seq,Command c,Result result){
        var direct=new Volume();
        var triggered=new Volume();
        var trades=result.trades();
        for(var fill:trades)(fill.taker()==c.id()?direct:triggered).add(fill);
        if(recent.size()==HISTORY)recent.removeLast();
        recent.addFirst(new Entry(seq,c,result.outcome(),trades.size(),direct.lots,triggered.lots,
            direct.vwap(),triggered.vwap(),List.copyOf(trades.subList(0,Math.min(DETAIL,trades.size())))));
    }
    List<Entry> entries(){return List.copyOf(recent);}

    record Depth(long bidLots,long askLots,Integer spread,Double midpoint,Double imbalance){
        String jsonFields(){
            return "\"bidLots\":"+bidLots+",\"askLots\":"+askLots+",\"spread\":"+spread+
                ",\"midpoint\":"+midpoint+",\"imbalance\":"+imbalance;
        }
    }
    static Depth depth(View v){
        long bids=v.bids().stream().mapToLong(Level::visible).sum();
        long asks=v.asks().stream().mapToLong(Level::visible).sum();
        Integer spread=null;
        Double midpoint=null;
        if(bids>0&&asks>0){
            int bid=v.bids().getFirst().price(),ask=v.asks().getFirst().price();
            spread=ask-bid;
            midpoint=(bid+(long)ask)/2.0;
        }
        return new Depth(bids,asks,spread,midpoint,bids+asks==0?null:(bids-asks)/(double)(bids+asks));
    }
}

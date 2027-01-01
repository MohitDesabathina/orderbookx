package book;

import java.util.*;

/** Single-writer matching state. Prices and quantities are integral. */
public final class Book {
    public enum Type { LIMIT, MARKET, IOC, FOK, ICEBERG, STOP, CANCEL }
    public record Command(long id, int owner, Type type, boolean buy, int price, int qty, int peak) {
        public Command {
            Objects.requireNonNull(type);
            boolean zeroPrice = type==Type.MARKET || type==Type.CANCEL;
            if (id<=0 || id>9_007_199_254_740_991L || owner<=0 || price<0 || price>1_000_000_000 || zeroPrice!=(price==0)
                || qty<0 || qty>1_000_000 || (type==Type.CANCEL)!=(qty==0)
                || peak<0 || peak>qty || (type==Type.ICEBERG)!=(peak>0))
                throw new IllegalArgumentException("Invalid order fields");
        }
    }
    record Fill(long maker, long taker, int ticks, int lots) {}
    record Level(int price, long visible) {}
    record View(List<Level> bids,List<Level> asks,int last,int stops) {}
    record Result(List<Fill> trades, String outcome) {}
    private static final class Order {
        final Command c;
        int remaining, shown;
        long armedAt;
        Order(Command c){ this.c=c; remaining=c.qty; refresh(); }
        void refresh(){ shown=c.peak==0?remaining:Math.min(c.peak,remaining); }
    }
    private final NavigableMap<Integer,LinkedHashSet<Order>> bids=new TreeMap<>(Comparator.reverseOrder());
    private final NavigableMap<Integer,LinkedHashSet<Order>> asks=new TreeMap<>();
    private final Set<Long> used=new HashSet<>();
    private final Map<Long,Order> open=new HashMap<>();
    // Most easily triggered price comes first on both sides.
    private final NavigableMap<Integer,Set<Order>> buyStops=new TreeMap<>();
    private final NavigableMap<Integer,Set<Order>> sellStops=new TreeMap<>(Comparator.reverseOrder());
    private int stopCount;
    private long nextArrival;
    private int last;
    private long unused=1;
    boolean used(long id){return used.contains(id);}
    long suggestedId(){return unused;}

    private NavigableMap<Integer,LinkedHashSet<Order>> side(boolean buy){return buy?bids:asks;}
    private NavigableMap<Integer,Set<Order>> stopSide(boolean buy){return buy?buyStops:sellStops;}
    private boolean triggered(Command c){return last>0 && (c.buy?last>=c.price:last<=c.price);}
    private boolean crosses(Command c,int price){
        return c.type==Type.STOP || c.type==Type.MARKET || (c.buy?price<=c.price:price>=c.price);
    }

    // A replenished slice queues behind every already visible order at that level.
    // Before an own order only the first slice of each preceding maker is usable.
    private boolean canFill(Command c){
        long need=c.qty;
        for(var level:side(!c.buy).entrySet()){
            if(!crosses(c,level.getKey())) break;
            long reserve=0;
            for(var maker:level.getValue()){
                if(maker.c.owner==c.owner) return false;
                need-=maker.shown;
                if(need<=0) return true;
                reserve+=maker.remaining-maker.shown;
            }
            need-=reserve;
            if(need<=0) return true;
        }
        return false;
    }

    private Result cancel(Command c){
        Order o=open.get(c.id);
        if(o==null || c.owner!=o.c.owner) return new Result(List.of(),"not open for owner");
        open.remove(c.id);
        if(o.c.type==Type.STOP){
            var index=stopSide(o.c.buy);
            var orders=index.get(o.c.price);
            orders.remove(o);
            if(orders.isEmpty()) index.remove(o.c.price);
            stopCount--;
        }else{
            var book=side(o.c.buy);
            var queue=book.get(o.c.price);
            queue.remove(o);
            if(queue.isEmpty()) book.remove(o.c.price);
        }
        return new Result(List.of(),"cancelled");
    }

    public Result apply(Command c){
        if(c.type==Type.CANCEL)return cancel(c);
        if(!used.add(c.id))return new Result(List.of(),"duplicate");
        while(used.contains(unused))unused++;
        var incoming=new Order(c);
        if(c.type==Type.STOP && !triggered(c)){
            incoming.armedAt=nextArrival++;
            stopSide(c.buy).computeIfAbsent(c.price,k->new HashSet<>()).add(incoming);
            stopCount++;
            open.put(c.id,incoming);
            return new Result(List.of(),"armed");
        }
        if(c.type==Type.FOK && !canFill(c))return new Result(List.of(),"unfilled");
        var pending=new ArrayDeque<Order>();
        var fills=new ArrayList<Fill>();
        String status=match(incoming,pending,fills);
        while(!pending.isEmpty()) match(pending.removeFirst(),pending,fills);
        return new Result(List.copyOf(fills),status);
    }

    // Multiple crossed thresholds share one trade timestamp. Restore global
    // arrival priority within that batch, behind earlier pending triggers.
    private void activate(Deque<Order> pending){
        if((buyStops.isEmpty() || buyStops.firstKey()>last)
            && (sellStops.isEmpty() || sellStops.firstKey()<last)) return;
        var batch=new ArrayList<Order>();
        while(!buyStops.isEmpty() && buyStops.firstKey()<=last)
            batch.addAll(buyStops.pollFirstEntry().getValue());
        while(!sellStops.isEmpty() && sellStops.firstKey()>=last)
            batch.addAll(sellStops.pollFirstEntry().getValue());
        batch.sort(Comparator.comparingLong(o->o.armedAt));
        stopCount-=batch.size();
        for(Order order:batch){
            open.remove(order.c.id);
            pending.addLast(order);
        }
    }

    private String match(Order in,Deque<Order> pending,List<Fill> fills){
        Command c=in.c;
        var opposite=side(!c.buy);
        while(in.remaining>0 && !opposite.isEmpty()){
            int price=opposite.firstKey();
            if(!crosses(c,price))break;
            var level=opposite.get(price);
            Order maker=level.getFirst();
            if(maker.c.owner==c.owner)return "self trade prevented";
            int size=Math.min(in.remaining,maker.shown);
            in.remaining-=size;
            maker.remaining-=size;
            maker.shown-=size;
            fills.add(new Fill(maker.c.id,c.id,price,size));
            if(maker.shown==0){
                level.removeFirst();
                if(maker.remaining==0) open.remove(maker.c.id);
                else {maker.refresh();level.addLast(maker);}
                if(level.isEmpty())opposite.remove(price);
            }
            int previous=last;
            last=price;
            if(stopCount!=0 && previous!=last) activate(pending);
        }
        if(in.remaining==0)return "filled";
        if(c.type!=Type.LIMIT && c.type!=Type.ICEBERG)return "remainder expired";
        in.refresh();
        side(c.buy).computeIfAbsent(c.price,k->new LinkedHashSet<>()).addLast(in);
        open.put(c.id,in);
        return "resting";
    }

    private List<Level> levels(NavigableMap<Integer,LinkedHashSet<Order>> side){
        return side.entrySet().stream().limit(20).map(e->new Level(e.getKey(),
            e.getValue().stream().mapToLong(o->o.shown).sum())).toList();
    }
    View view(){return new View(levels(bids),levels(asks),last,stopCount);}
    long restingLots(){return open.values().stream().mapToLong(o->o.remaining).sum();}
}



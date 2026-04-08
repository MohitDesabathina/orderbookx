package book;

import java.util.concurrent.TimeUnit;
import java.nio.file.*;
import java.io.*;
import org.HdrHistogram.Histogram;
import org.openjdk.jmh.annotations.*;
import static book.Book.*;

@State(Scope.Thread)
@BenchmarkMode(Mode.SampleTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class Latency {
    Book book;
    long id;
    @Setup(org.openjdk.jmh.annotations.Level.Iteration)
    public void seed(){
        book=new Book(); id=1;
        for(int i=0;i<10000;i++){
            boolean buy=i%2==0;
            book.apply(new Command(id++,1,Type.LIMIT,buy,buy?9900-i%100:10100+i%100,1000,0));
        }
    }
    @Benchmark
    public Object take(){
        // Replace liquidity periodically so all measured market orders fill.
        if(id%1024==0) book.apply(new Command(id++,1,Type.LIMIT,false,10100,1024,0));
        return book.apply(new Command(id++,2,Type.MARKET,true,0,1,0));
    }
    public static void main(String[] args)throws Exception{
        Latency test=new Latency();
        test.seed();
        for(int i=0;i<20000;i++)test.take();
        int n=100000;
        long[] observations=new long[n];
        Histogram hist=new Histogram(3);
        long base=System.nanoTime();
        for(int i=0;i<n;i++){
            long due=base+10000L*i;
            while(System.nanoTime()<due)Thread.onSpinWait();
            test.take();
            long latency=System.nanoTime()-due;
            observations[i]=latency;
            hist.recordValue(latency);
        }
        try(var w=Files.newBufferedWriter(Path.of("target","latency.csv"))){
            w.write("scheduled_to_finish_ns\n");
            for(long l:observations){w.write(Long.toString(l));w.newLine();}
        }
        for(double p:new double[]{50,95,99})System.out.println(p+"% ns "+hist.getValueAtPercentile(p));
    }
}

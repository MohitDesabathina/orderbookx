package book;

import java.nio.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.zip.CRC32C;
import java.io.IOException;
import static java.nio.file.StandardOpenOption.*;
import static book.Book.*;

/** CRC32C detects damaged frames, not malicious edits. */
final class Journal implements AutoCloseable {
    static final int SIZE=44, MAGIC=0x4f425801;
    private final FileChannel channel;
    private final Book book=new Book();
    private final ExecutionAudit audit=new ExecutionAudit();
    static final class Stale extends RuntimeException {}
    static final class RetryConflict extends IllegalArgumentException {
        RetryConflict(String message){super(message);}
    }

    // Never retain an extra, potentially unbounded copy of the fill history.
    private Result retry(Command command){
        for(var entry:audit.entries()){
            var original=entry.command();
            if(original.id()!=command.id() || original.type()==Type.CANCEL ||
                    entry.outcome().equals("duplicate"))continue;
            if(!original.equals(command))
                throw new RetryConflict("Order ID already used with different fields.");
            if(entry.fillCount()!=entry.fills().size())
                throw new RetryConflict("Order recorded. Full fill details exceed the retry window.");
            return new Result(entry.fills(),entry.outcome());
        }
        throw new RetryConflict("Order recorded outside the retry window. Inspect the journal.");
    }

    private long next=1;
    private boolean failed;
    Journal(Path file) throws IOException {
        channel=FileChannel.open(file,CREATE,READ,WRITE);
        try{
            if(channel.tryLock()==null)throw new IOException("Journal in use");
            if(channel.size()%SIZE!=0)throw new IOException("Torn journal tail");
            var buf=ByteBuffer.allocate(SIZE);
            long frames=channel.size()/SIZE;
            while(next<=frames){
                buf.clear();
                while(buf.hasRemaining()) if(channel.read(buf)<0)throw new IOException("Unexpected EOF");
                var c=decode(buf.array(),next);
                var result=book.apply(c);
                if(frames-next<ExecutionAudit.HISTORY)audit.append(next,c,result);
                next++;
            }
        }catch(Throwable e){channel.close();throw e;}
    }
    private static int checksum(byte[] bytes){
        var crc=new CRC32C();
        crc.update(bytes,0,SIZE-4);
        return (int)crc.getValue();
    }
    static byte[] encode(Command c,long seq){
        var buf=ByteBuffer.allocate(SIZE);
        buf.putInt(MAGIC).putLong(seq).putLong(c.id()).putInt(c.owner())
            .put((byte)c.type().ordinal()).put((byte)(c.buy()?1:0)).putShort((short)0)
            .putInt(c.price()).putInt(c.qty()).putInt(c.peak());
        buf.putInt(checksum(buf.array()));
        return buf.array();
    }
    static Command decode(byte[] bytes,long seq) throws IOException {
        if(bytes.length!=SIZE)throw new IOException("Bad length");
        var buf=ByteBuffer.wrap(bytes);
        if(buf.getInt()!=MAGIC || buf.getLong()!=seq || buf.getInt(SIZE-4)!=checksum(bytes))
            throw new IOException("Invalid frame "+seq);
        long id=buf.getLong();
        int owner=buf.getInt(),type=Byte.toUnsignedInt(buf.get()),side=Byte.toUnsignedInt(buf.get());
        if(type>=Type.values().length || side>1 || buf.getShort()!=0)throw new IOException("Invalid flags");
        try{return new Command(id,owner,Type.values()[type],side==1,buf.getInt(),buf.getInt(),buf.getInt());}
        catch(IllegalArgumentException e){throw new IOException("Invalid order",e);}
    }
    synchronized Result submit(Command c) throws IOException {
        return submit(c,null);
    }
    synchronized Result submit(Command c,Long expectedRevision) throws IOException {
        if(failed)throw new IOException("Reopen and verify journal");
        if(expectedRevision!=null && expectedRevision<0)throw new IllegalArgumentException();
        if(c.type()!=Type.CANCEL && book.used(c.id()))return retry(c);
        if(expectedRevision!=null && expectedRevision!=next-1)throw new Stale();
        var frame=ByteBuffer.wrap(encode(c,next));
        failed=true;
        while(frame.hasRemaining())channel.write(frame);
        channel.force(true);
        var result=book.apply(c);
        audit.append(next,c,result);
        next++;
        failed=false;
        return result;
    }
    synchronized java.util.List<ExecutionAudit.Entry> audit(){return audit.entries();}
    synchronized long suggestedId(){return book.suggestedId();}
    synchronized long next(){return next;}
    synchronized View view(){return book.view();}
    public synchronized void close() throws IOException {failed=true;channel.close();}
}

package hfiles.hshare;
import java.util.*;

/** A queue entry can expand into multiple LocalSend file IDs. Worker thread only. */
final class Receipts<T> {
    private final Map<String,T> pending=new HashMap<>();
    private final Set<T> offered=new HashSet<>();
    void offer(String id,T entry){ pending.put(id,entry); offered.add(entry); }
    void confirmed(String id){ pending.remove(id); }
    Set<T> complete(){
        Set<T> result=new HashSet<>(offered);
        for(T entry:pending.values())result.remove(entry);
        return result;
    }
}

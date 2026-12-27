package worldobserver;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** A single writer orders essential work with bounded, best-effort periodic exports. */
final class Store{
    private final Path root;
    private final String header;
    private final AtomicLong dropped = new AtomicLong();
    private final Semaphore periodic = new Semaphore(8);
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
        new LinkedBlockingQueue<Runnable>(), runnable -> {
            Thread thread = new Thread(runnable, "world-observer-export"); thread.setDaemon(true); return thread;
        });
    private final AtomicBoolean heartbeatQueued = new AtomicBoolean();
    private volatile String statusDetails;
    private String statusRequest = "", statusResult = "ready", reportedError = "";
    private Path eventSession;
    private BufferedWriter writer;
    private int segment;
    private long eventBytes;
    private volatile Exception failure;

    Store(Path root, String header){ this.root = root; this.header = header; }
    long dropped(){ return dropped.get(); }
    Exception failure(){ return failure; }

    void setStatusDetails(String details){ statusDetails = details; }

    void heartbeat(){
        if(heartbeatQueued.compareAndSet(false, true)){
            control(() -> {
                heartbeatQueued.set(false);
                writeState();
            }, null);
        }
    }

    void state(String request, String result){ control(() -> result(request, result), null); }

    void result(String request, String result) throws IOException{
        statusRequest = request;
        statusResult = result;
        writeState();
    }

    private void writeState() throws IOException{
        StringBuilder text = new StringBuilder(statusDetails);
        Observer.row(text, "request", statusRequest);
        Observer.row(text, "result", statusResult);
        Observer.row(text, "dropped_exports", dropped.get());
        Observer.row(text, "detail_error", reportedError);
        Files.createDirectories(root);
        atomicText(root.resolve("observer-status.tsv"), text.toString());
    }

    void control(Write action, Consumer<Exception> complete){
        executor.execute(() -> {
            Exception error = null;
            try{ action.run(); }
            catch(Exception caught){ error = caught; report(caught); }
            if(complete != null) complete.accept(error);
        });
    }

    boolean offer(Path session, String events, Map<String, String> snapshot, int number, int keep){
        if(!periodic.tryAcquire()){
            dropped.incrementAndGet();
            return false;
        }
        control(() -> {
            append(session, events);
            if(snapshot != null) snapshot(session, "snapshots/" + number, snapshot, keep);
        }, error -> periodic.release());
        return true;
    }

    private void append(Path session, String text) throws IOException{
        if(!session.equals(eventSession)){
            closeEvents();
            eventSession = session; segment = 0; eventBytes = 0;
        }
        if(writer == null || eventBytes > 4L * 1024 * 1024){
            closeEvents();
            Files.createDirectories(session);
            segment++;
            Path file = session.resolve(String.format("events-%05d.tsv", segment));
            writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
            writer.write(header); eventBytes = header.length();
            if(segment > 8) Files.deleteIfExists(session.resolve(String.format("events-%05d.tsv", segment - 8)));
        }
        try{
            writer.write(text); writer.flush(); eventBytes += text.getBytes(StandardCharsets.UTF_8).length;
        }catch(IOException error){
            try{ closeEvents(); }catch(IOException closeError){ error.addSuppressed(closeError); }
            throw error;
        }
    }

    private void closeEvents() throws IOException{
        BufferedWriter previous = writer;
        writer = null;
        if(previous != null) previous.close();
    }

    private void snapshot(Path session, String relativePath, Map<String, String> tables, int keep) throws IOException{
        Path directory = session.resolve(relativePath);
        Path parent = Files.createDirectories(directory.getParent());
        Path staging = Files.createTempDirectory(parent, ".snapshot-");
        try{
            for(Map.Entry<String, String> table : tables.entrySet()){
                Path file = staging.resolve(table.getKey());
                Files.createDirectories(file.getParent());
                Files.write(file, table.getValue().getBytes(StandardCharsets.UTF_8));
            }
            move(staging, directory);
        }finally{
            if(Files.exists(staging)) deleteTree(staging);
        }
        atomicText(session.resolve("latest.txt"), relativePath + "\n");
        atomicText(root.resolve("latest-session.txt"), session.getFileName() + "\n");
        atomicText(session.resolve("status.txt"), "recording\n");
        if(keep > 0){
            try(Stream<Path> paths = Files.list(parent)){
                Path[] ordered = paths.filter(p -> p.getFileName().toString().matches("[0-9]+"))
                    .sorted(Comparator.comparingInt(p -> Integer.parseInt(p.getFileName().toString()))).toArray(Path[]::new);
                for(int i = 0; i < ordered.length - keep; i++) deleteTree(ordered[i]);
            }
        }
    }

    void started(Path session, Consumer<Exception> complete){
        control(() -> {
            Files.createDirectories(session);
            atomicText(session.resolve("status.txt"), "recording\n");
        }, complete);
    }

    void capture(Path session, String events, Map<String, String> tables, String relativePath, String endReason,
                 Consumer<Exception> complete){
        control(() -> {
            try{
                append(session, events);
                snapshot(session, relativePath, tables, 0);
            }finally{
                if(endReason != null) finish(session, endReason);
            }
        }, complete);
    }

    void ended(Path session, String events, String reason, Consumer<Exception> complete){
        control(() -> {
            Files.createDirectories(session);
            try{ append(session, events); }
            finally{ finish(session, reason); }
        }, complete);
    }

    private void finish(Path session, String reason) throws IOException{
        try{ if(session.equals(eventSession)) closeEvents(); }
        finally{ atomicText(session.resolve("status.txt"), "ended\n" + reason + "\n"); }
    }

    void receipt(String id, String text) throws IOException{
        Path directory = Files.createDirectories(root.resolve("receipts"));
        atomicText(directory.resolve(id + ".tsv"), text);
    }

    void error(Exception error){ executor.execute(() -> report(error)); }

    private void report(Exception error){
        failure = error;
        if(error.toString().equals(reportedError)) return;
        reportedError = error.toString();
        arc.util.Log.err("World Observer detail export failed", error);
        try{
            Files.createDirectories(root);
            atomicText(root.resolve("error.txt"), reportedError + "\n");
        }catch(IOException ignored){ arc.util.Log.err(ignored); }
    }

    void await() throws Exception{ executor.submit(() -> {}).get(20, TimeUnit.SECONDS); }

    private static void atomicText(Path path, String text) throws IOException{
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        Files.write(temporary, text.getBytes(StandardCharsets.UTF_8));
        move(temporary, path);
    }

    private static void move(Path temporary, Path path) throws IOException{
        for(int attempt = 0; ; attempt++){
            try{
                try{ Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
                catch(java.nio.file.AtomicMoveNotSupportedException unsupported){
                    Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
                }
                return;
            }catch(AccessDeniedException busy){
                // A concurrent reader can temporarily prevent Windows from replacing a pointer.
                if(java.io.File.separatorChar != '\\' || attempt == 3) throw busy;
                try{ Thread.sleep(10L << attempt); }
                catch(InterruptedException interrupted){
                    Thread.currentThread().interrupt();
                    throw busy;
                }
            }
        }
    }

    private static void deleteTree(Path path) throws IOException{
        try(Stream<Path> stream = Files.walk(path)){
            for(Path file : (Iterable<Path>)stream.sorted(Comparator.reverseOrder())::iterator) Files.delete(file);
        }
    }

    interface Write{ void run() throws IOException; }
}

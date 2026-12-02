package expt.db.finance;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;

public final class Benchmark {
    private static final int ROWS=5000;
    private final DBUtils db;
    public Benchmark(DBUtils db) { this.db=db; }
    private static void drop(Connection c) {
        try(Statement s=c.createStatement()) { s.execute("DROP TABLE IF EXISTS finance.bench_sample"); } catch(SQLException ignored) { }
    }
    private static void plan(Connection c,String label,String sql,Object... args) throws SQLException {
        System.out.println("PLAN "+label);
        for(Map<String,Object> row:DBUtils.query(c,"EXPLAIN ANALYZE "+sql,args)) System.out.println("  "+row.values().iterator().next());
    }
    private static long millis(long startNanos) { return (System.nanoTime()-startNanos)/1000000L; }
    private long singleInserts(Connection c) throws SQLException {
        long start=System.nanoTime();
        try(PreparedStatement s=c.prepareStatement("INSERT INTO finance.bench_sample(id,client_id,amount,created,payload) VALUES(?,?,?,?,?)")) {
            s.setQueryTimeout(120);
            for(int i=1;i<=ROWS;i++) {
                s.setInt(1,i); s.setInt(2,i%10+1); s.setInt(3,i);
                s.setDate(4,java.sql.Date.valueOf("2026-01-01")); s.setString(5,"row-"+i);
                s.executeUpdate();
            }
        }
        c.commit(); return millis(start);
    }
    private long batchInserts(Connection c) throws SQLException {
        long start=System.nanoTime();
        try(PreparedStatement s=c.prepareStatement("INSERT INTO finance.bench_sample(id,client_id,amount,created,payload) VALUES(?,?,?,?,?)")) {
            s.setQueryTimeout(120);
            for(int i=1;i<=ROWS;i++) {
                s.setInt(1,i); s.setInt(2,i%10+1); s.setInt(3,i);
                s.setDate(4,java.sql.Date.valueOf("2026-01-01")); s.setString(5,"row-"+i);
                s.addBatch();
                if(i%500==0) s.executeBatch();
            }
            s.executeBatch();
        }
        c.commit(); return millis(start);
    }
    private static long timedCount(Connection c,String sql,Object... args) throws SQLException {
        long start=System.nanoTime(); DBUtils.number(c,sql,args); return millis(start);
    }
    public void run() throws Exception {
        try(Connection c=db.open()) {
            c.setAutoCommit(false); drop(c); c.commit();
            try(Statement s=c.createStatement()) {
                s.execute("CREATE TABLE finance.bench_sample(id INTEGER PRIMARY KEY,client_id INTEGER NOT NULL,"
                    +"amount INTEGER NOT NULL,created DATE NOT NULL,payload VARCHAR(64) NOT NULL)");
            }
            c.commit();
            long single=singleInserts(c);
            try(Statement s=c.createStatement()) { s.execute("TRUNCATE finance.bench_sample"); }
            c.commit();
            long batch=batchInserts(c);
            Checks.that(DBUtils.number(c,"SELECT count(*) FROM finance.bench_sample")==ROWS,"Batch insert writes the same row count as single inserts");
            System.out.println("BENCH insert rows="+ROWS+" single_ms="+single+" batch_ms="+batch
                +" speedup="+(batch==0?"n/a":String.format("%.2fx",single/(double)batch)));

            try(Statement s=c.createStatement()) { s.execute("ANALYZE finance.bench_sample"); }
            c.commit();
            String filter="SELECT count(*) FROM finance.bench_sample WHERE client_id=? AND amount>?";
            long noIndex=timedCount(c,filter,7,100);
            plan(c,"bench filter without index",filter,7,100);
            try(Statement s=c.createStatement()) { s.execute("CREATE INDEX idx_bench_client ON finance.bench_sample(client_id,amount)"); s.execute("ANALYZE finance.bench_sample"); }
            c.commit();
            long withIndex=timedCount(c,filter,7,100);
            plan(c,"bench filter with composite index",filter,7,100);
            System.out.println("BENCH filter seq_ms="+noIndex+" indexed_ms="+withIndex);

            plan(c,"report client",Reports.sql("client"));
            plan(c,"report product",Reports.sql("product"));
            plan(c,"report month",Reports.sql("month"),java.sql.Date.valueOf("2018-07-01"),java.sql.Date.valueOf("2018-08-01"));
            drop(c); c.commit();
            Checks.that(DBUtils.number(c,"SELECT count(*) FROM pg_tables WHERE schemaname='finance' AND tablename='bench_sample'")==0,"Benchmark table dropped after measurement");
        }
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=1) throw new IllegalArgumentException("Usage: Benchmark config/db.properties");
        try(DBUtils db=DBUtils.interactive(Path.of(args[0]))) {
            new Benchmark(db).run(); System.out.println("BENCHMARK_CHECKS_PASSED="+Checks.total());
        }
    }
}

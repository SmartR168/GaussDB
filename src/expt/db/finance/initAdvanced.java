package expt.db.finance;
import java.sql.*;
public final class initAdvanced {
    private static final String[] TABLES={"account_balance","fund_flow","product_rate","product_quota","asset_income","audit_log"};
    public static void run(DBUtils db) throws Exception {
        try(Connection c=db.open()) {
            if(DBUtils.number(c,"SELECT count(*) FROM pg_tables WHERE schemaname='finance' AND tablename IN ('account_balance','fund_flow','product_rate','product_quota','asset_income','audit_log')")!=0)
                throw new IllegalStateException("Advanced tables already exist; initialization stopped without dropping data");
            c.setAutoCommit(false);
            try {
                SqlFiles.execute(c,"scripts/04_advanced_schema.sql");
                SqlFiles.execute(c,"scripts/04_advanced_seed.sql");
                for(String table:TABLES) System.out.println("ADVANCED_SEED "+table+"="+DBUtils.number(c,"SELECT count(*) FROM finance."+table));
                if(DBUtils.number(c,"SELECT count(*) FROM finance.account_balance")!=10) throw new SQLException("Expected one balance row per seeded card");
                if(DBUtils.number(c,"SELECT count(*) FROM finance.product_quota WHERE sold_quota<>0")!=4) throw new SQLException("Expected seeded quota usage for four products");
                c.commit(); System.out.println("ADVANCED_SCHEMA_CREATED: 6 extension tables");
            } catch(Exception e) { c.rollback(); throw e; }
        }
    }
}

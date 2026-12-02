package expt.db.finance;
import java.sql.*;
public final class Reconcile {
    private static void zero(Connection c,String label,String sql) throws Exception {
        long violations=DBUtils.number(c,sql);
        System.out.println("RECONCILE "+label+" violations="+violations);
        Checks.that(violations==0,"Reconciliation holds: "+label);
    }
    public static void run(DBUtils db) throws Exception {
        try(Connection c=db.open()) {
            zero(c,"card balance equals net fund flow",
                "SELECT count(*) FROM finance.account_balance b WHERE b.balance<>"
                +"(SELECT COALESCE(SUM(CASE WHEN f.direction='IN' THEN f.amount ELSE -f.amount END),0)"
                +" FROM finance.fund_flow f WHERE f.b_number=b.b_number)");
            zero(c,"sold quota equals current holdings",
                "SELECT count(*) FROM finance.product_quota q WHERE q.sold_quota<>"
                +"(SELECT COALESCE(SUM(a.a_quantity),0) FROM finance.financial_asset a WHERE a.a_product_id=q.p_id)");
            zero(c,"every card has exactly one balance row",
                "SELECT count(*) FROM finance.bank_card b WHERE NOT EXISTS"
                +"(SELECT 1 FROM finance.account_balance a WHERE a.b_number=b.b_number)");
            zero(c,"no balance row outlives its card",
                "SELECT count(*) FROM finance.account_balance a WHERE NOT EXISTS"
                +"(SELECT 1 FROM finance.bank_card b WHERE b.b_number=a.b_number)");
            zero(c,"every committed investment request has one event",
                "SELECT count(*) FROM finance.command_request r WHERE r.result_code='SUCCESS'"
                +" AND r.action IN ('BUY','REDEEM') AND NOT EXISTS"
                +"(SELECT 1 FROM finance.transaction_event e WHERE e.request_id=r.request_id)");
            zero(c,"settled income references an existing holding",
                "SELECT count(*) FROM finance.asset_income i WHERE NOT EXISTS"
                +"(SELECT 1 FROM finance.financial_asset a WHERE a.a_id=i.a_id)");
            zero(c,"no flow row records a negative balance",
                "SELECT count(*) FROM finance.fund_flow WHERE balance_after<0");
        }
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=1) throw new IllegalArgumentException("Usage: Reconcile config/db.properties");
        try(DBUtils db=DBUtils.interactive(java.nio.file.Path.of(args[0]))) {
            run(db); System.out.println("RECONCILE_CHECKS_PASSED="+Checks.total());
        }
    }
}

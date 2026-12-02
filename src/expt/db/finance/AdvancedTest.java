package expt.db.finance;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

public final class AdvancedTest {
    private static final int CLIENT=911001,ASSET=920101;
    private static final String CARD_A="9300000000000911001",CARD_B="9300000000000911002";
    private final DBUtils db;
    private final Service service;
    public AdvancedTest(DBUtils db) { this.db=db; service=new Service(db); }
    private long number(String sql,Object... args) throws Exception {
        try(Connection c=db.open()) { return DBUtils.number(c,sql,args); }
    }
    private long balance(String card) throws Exception {
        return number("SELECT balance FROM finance.account_balance WHERE b_number=?",card);
    }
    private List<Object> race(Callable<Service.Receipt> a,Callable<Service.Receipt> b) throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(2); CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
        List<Future<Object>> futures=new ArrayList<>();
        try {
            for(Callable<Service.Receipt> job:Arrays.asList(a,b)) futures.add(pool.submit(()->{
                ready.countDown(); if(!start.await(10,TimeUnit.SECONDS)) throw new TimeoutException("Start gate");
                try { return job.call(); } catch(SQLException e) { return e; }
            }));
            if(!ready.await(10,TimeUnit.SECONDS)) throw new TimeoutException("Workers not ready"); start.countDown();
            List<Object> results=new ArrayList<>(); for(Future<Object> f:futures) results.add(f.get(100,TimeUnit.SECONDS));
            System.out.println("CONCURRENT_RESULTS "+results); return results;
        } finally { start.countDown(); for(Future<?> f:futures) f.cancel(true); pool.shutdownNow(); pool.awaitTermination(5,TimeUnit.SECONDS); }
    }
    public void run() throws Exception {
        try { scenario(); } finally { cleanup(); }
        Checks.that(number("SELECT count(*) FROM finance.client")==10 && number("SELECT count(*) FROM finance.bank_card")==10
            && number("SELECT count(*) FROM finance.financial_asset")==4 && number("SELECT count(*) FROM finance.command_request")==4
            && number("SELECT count(*) FROM finance.transaction_event")==4,"Advanced cleanup restores 10/10/4/4/4/4");
        Checks.that(number("SELECT count(*) FROM finance.product_quota q WHERE q.sold_quota<>"
            +"(SELECT COALESCE(SUM(a.a_quantity),0) FROM finance.financial_asset a WHERE a.a_product_id=q.p_id)")==0,"Quota usage matches holdings after cleanup");
        Checks.that(number("SELECT count(*) FROM finance.audit_log WHERE action='TRANSFER'")>0,"Audit trail survives business cleanup");
    }
    private void scenario() throws Exception {
        Checks.that(number("SELECT count(*) FROM finance.client WHERE c_id=?",CLIENT)==0
            && number("SELECT count(*) FROM finance.command_request WHERE request_id LIKE 'adv_%'")==0,"Advanced test namespace is empty");
        service.openAccount(CLIENT,"资金测试","990000000000911001","19900911001","fund@example.test");
        service.openCard(CARD_A,"储蓄卡",CLIENT); service.openCard(CARD_B,"储蓄卡",CLIENT);
        Checks.that(balance(CARD_A)==0 && balance(CARD_B)==0,"New card opens with a zero balance row");

        Checks.invalid(()->service.deposit("adv_bad",CARD_A,CLIENT,0),"Non-positive deposit rejected before transaction");
        Checks.rejects(()->service.deposit("adv_wrongowner",CARD_A,1,100),"P0002","Deposit into another client's card rejected");
        service.deposit("adv_dep1",CARD_A,CLIENT,1000);
        Checks.that(balance(CARD_A)==1000,"Deposit updates balance");
        Checks.that(number("SELECT count(*) FROM finance.fund_flow WHERE request_id='adv_dep1' AND direction='IN' AND amount=1000")==1,"Deposit writes one inbound flow");

        service.transfer("adv_tr1",CARD_A,CARD_B,CLIENT,400);
        Checks.that(balance(CARD_A)==600 && balance(CARD_B)==400,"Transfer moves funds between cards");
        Checks.that(number("SELECT count(*) FROM finance.fund_flow WHERE request_id='adv_tr1'")==2,"Transfer writes paired outbound and inbound flows");
        Checks.that(service.transfer("adv_tr1",CARD_A,CARD_B,CLIENT,400).replay && balance(CARD_A)==600,"Transfer replay does not move funds twice");
        Checks.rejects(()->service.transfer("adv_tr1",CARD_A,CARD_B,CLIENT,401),"P0001","Transfer request reused with a different amount rejected");
        Checks.rejects(()->service.transfer("adv_tr_over",CARD_A,CARD_B,CLIENT,100000),"P0001","Transfer beyond balance rejected");
        Checks.that(number("SELECT count(*) FROM finance.fund_flow WHERE request_id='adv_tr_over'")==0,"Rejected transfer leaves no flow");
        Checks.invalid(()->service.transfer("adv_self",CARD_A,CARD_A,CLIENT,1),"Transfer to the same card rejected");
        Checks.rejects(()->service.transfer("adv_other",CARD_A,"6222021302020000001",CLIENT,1),"P0002","Transfer into another client's card rejected");

        List<Object> both=race(()->service.transfer("adv_race_ab",CARD_A,CARD_B,CLIENT,300),()->service.transfer("adv_race_ba",CARD_B,CARD_A,CLIENT,300));
        Checks.that(both.stream().allMatch(x->x instanceof Service.Receipt),"Opposite concurrent transfers both commit under one lock order");
        Checks.that(balance(CARD_A)==600 && balance(CARD_B)==400,"Opposite concurrent transfers preserve both balances");

        long sold=number("SELECT sold_quota FROM finance.product_quota WHERE p_id=1");
        Checks.rejects(()->service.buyFromCard("adv_overquota",ASSET,CLIENT,1,99999,java.sql.Date.valueOf("2026-01-01"),CARD_A),"P0001","Purchase beyond remaining product quota rejected");
        Checks.that(number("SELECT sold_quota FROM finance.product_quota WHERE p_id=1")==sold,"Rejected purchase does not consume quota");
        Checks.rejects(()->service.buyFromCard("adv_nomoney",ASSET,CLIENT,1,5000,java.sql.Date.valueOf("2026-01-01"),CARD_B),"P0001","Purchase beyond card balance rejected");
        service.buyFromCard("adv_buy1",ASSET,CLIENT,1,100,java.sql.Date.valueOf("2026-01-01"),CARD_A);
        Checks.that(balance(CARD_A)==500,"Card-funded purchase debits the card");
        Checks.that(number("SELECT sold_quota FROM finance.product_quota WHERE p_id=1")==sold+100,"Card-funded purchase consumes quota");
        Checks.that(number("SELECT count(*) FROM finance.fund_flow WHERE request_id='adv_buy1' AND direction='OUT'")==1,"Purchase writes one outbound flow");

        service.settle("adv_set1",ASSET,CLIENT,java.sql.Date.valueOf("2027-01-01"));
        Checks.that(number("SELECT computed_income FROM finance.asset_income WHERE a_id=?",ASSET)==3,"Settlement computes 100 at 350bp for 365 days as 3");
        Checks.that(number("SELECT held_days FROM finance.asset_income WHERE a_id=?",ASSET)==365,"Settlement records the held day count");
        Checks.that(service.settle("adv_set1",ASSET,CLIENT,java.sql.Date.valueOf("2027-01-01")).replay
            && number("SELECT count(*) FROM finance.asset_income WHERE a_id=?",ASSET)==1,"Settlement replay keeps exactly one income row");
        Checks.rejects(()->service.settle("adv_set_early",ASSET,CLIENT,java.sql.Date.valueOf("2025-01-01")),"P0001","Settlement before the purchase date rejected");

        service.freeze("adv_freeze",ASSET,CLIENT);
        Checks.that("冻结".equals(statusOf()),"Freeze switches the holding to 冻结");
        Checks.rejects(()->service.redeemToCard("adv_frozen",ASSET,CLIENT,CARD_A),"P0001","Frozen holding cannot be redeemed to a card");
        Checks.rejects(()->service.freeze("adv_freeze_again",ASSET,CLIENT),"P0001","Freezing a frozen holding rejected");
        service.unfreeze("adv_unfreeze",ASSET,CLIENT);
        Checks.that("可用".equals(statusOf()),"Unfreeze restores the holding to 可用");

        service.redeemToCard("adv_red1",ASSET,CLIENT,CARD_A);
        Checks.that(balance(CARD_A)==603,"Redemption returns principal and settled income to the card");
        Checks.that(number("SELECT sold_quota FROM finance.product_quota WHERE p_id=1")==sold,"Redemption releases the consumed quota");
        Checks.that(number("SELECT count(*) FROM finance.asset_income WHERE a_id=?",ASSET)==0
            && number("SELECT count(*) FROM finance.financial_asset WHERE a_id=?",ASSET)==0,"Redemption clears the holding and its settlement");
        Checks.that(number("SELECT income FROM finance.transaction_event WHERE request_id='adv_red1'")==3,"Redemption event keeps the settled income");
        Checks.that(number("SELECT count(*) FROM finance.audit_log WHERE action='TRANSFER' AND result_code='FAILED'")>0,"Audit log records rejected operations");
        Checks.that(number("SELECT count(*) FROM finance.fund_flow f WHERE f.b_number=? AND f.balance_after<0",CARD_A)==0,"No flow row records a negative balance");
        Checks.that(balance(CARD_A)+balance(CARD_B)==1003,"Card balances equal deposits plus settled income");
        DBUtils.print(service.flows(CLIENT)); DBUtils.print(service.quotas()); DBUtils.print(service.audits(10));
    }
    private String statusOf() throws Exception {
        try(Connection c=db.open()) {
            return DBUtils.query(c,"SELECT a_status FROM finance.financial_asset WHERE a_id=?",ASSET).get(0).get("a_status").toString().trim();
        }
    }
    private void cleanup() throws Exception {
        try(Connection c=db.open()) {
            c.setAutoCommit(false);
            try {
                DBUtils.update(c,"DELETE FROM finance.fund_flow WHERE request_id LIKE 'adv_%'");
                DBUtils.update(c,"DELETE FROM finance.asset_income WHERE a_client_id=?",CLIENT);
                DBUtils.update(c,"DELETE FROM finance.transaction_event WHERE request_id LIKE 'adv_%'");
                DBUtils.update(c,"DELETE FROM finance.command_request WHERE request_id LIKE 'adv_%'");
                DBUtils.update(c,"DELETE FROM finance.financial_asset WHERE a_client_id=?",CLIENT);
                DBUtils.update(c,"DELETE FROM finance.account_balance WHERE b_number IN (SELECT b_number FROM finance.bank_card WHERE b_client_id=?)",CLIENT);
                DBUtils.update(c,"DELETE FROM finance.bank_card WHERE b_client_id=?",CLIENT);
                DBUtils.update(c,"DELETE FROM finance.client WHERE c_id=?",CLIENT);
                DBUtils.update(c,"UPDATE finance.product_quota q SET sold_quota=(SELECT COALESCE(SUM(a.a_quantity),0) FROM finance.financial_asset a WHERE a.a_product_id=q.p_id)");
                c.commit(); System.out.println("ADVANCED_CLEANUP_DONE (audit_log retained)");
            } catch(Exception e) { c.rollback(); throw e; }
        }
    }
}

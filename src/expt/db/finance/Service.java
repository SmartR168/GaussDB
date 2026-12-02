package expt.db.finance;

import expt.db.finance.dao.*;
import java.sql.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

public final class Service {
    private final DBUtils db;
    public Service(DBUtils db) { this.db=db; }
    @FunctionalInterface interface Work<T> { T run(Connection c) throws Exception; }
    private <T> T transaction(Work<T> work) throws Exception {
        try(Connection c=db.open()) {
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            c.setAutoCommit(false);
            try { T result=work.run(c); c.commit(); return result; }
            catch(Exception e) { try { c.rollback(); } catch(SQLException rollback) { e.addSuppressed(rollback); } throw e; }
        }
    }
    private static void positive(int id) { if(id<=0) throw new IllegalArgumentException("ID and quantity must be positive"); }
    @FunctionalInterface interface Op<T> { T run() throws Exception; }
    @FunctionalInterface interface VoidOp { void run() throws Exception; }
    private void audit(String action,String target,String payload,String result,String state) {
        try(Connection c=db.open()) {
            new AuditLog(c).insert(db.user(),action,target,digest(payload),result,state);
        } catch(Exception e) { System.out.println("AUDIT_WRITE_FAILED "+action+" "+target+": "+e.getMessage()); }
    }
    private <T> T audited(String action,String target,String payload,Op<T> op) throws Exception {
        try { T value=op.run(); audit(action,target,payload,"SUCCESS",null); return value; }
        catch(Exception e) { audit(action,target,payload,"FAILED",e instanceof SQLException?((SQLException)e).getSQLState():null); throw e; }
    }
    private void auditedVoid(String action,String target,String payload,VoidOp op) throws Exception {
        try { op.run(); audit(action,target,payload,"SUCCESS",null); }
        catch(Exception e) { audit(action,target,payload,"FAILED",e instanceof SQLException?((SQLException)e).getSQLState():null); throw e; }
    }
    private static void text(String value,int max,String label) {
        if(value==null || value.trim().isEmpty() || !value.equals(value.trim()) || value.length()>max)
            throw new IllegalArgumentException("Invalid "+label);
    }
    private static void contact(String name,String phone,String mail) {
        text(name,100,"name");
        if(phone==null || !phone.matches("[0-9]{11}")) throw new IllegalArgumentException("Expected an 11-digit phone");
        text(mail,30,"email");
        if(!mail.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) throw new IllegalArgumentException("Invalid email");
    }
    private static void one(int affected) throws SQLException {
        if(affected!=1) throw new SQLException("Expected one affected row; actual="+affected,"P0002");
    }
    private static void lockClient(Connection c,int id) throws SQLException {
        if(DBUtils.query(c,"SELECT c_id FROM finance.client WHERE c_id=? FOR UPDATE",id).isEmpty())
            throw new SQLException("Client does not exist","P0002");
    }
    public List<Map<String,Object>> clients() throws SQLException { try(Connection c=db.open()) { return new Client(c).list(); } }
    public Map<String,List<Map<String,Object>>> detail(int id) throws SQLException {
        positive(id);
        try(Connection c=db.open()) {
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ); c.setAutoCommit(false);
            try {
                Map<String,List<Map<String,Object>>> rows=new LinkedHashMap<>();
                rows.put("client",new Client(c).byId(id));
                rows.put("bank_card",new BankCard(c).byClient(id));
                rows.put("financial_asset",new FinancialAsset(c).byClient(id)); c.commit(); return rows;
            } catch(SQLException e) { c.rollback(); throw e; }
        }
    }
    public List<Map<String,Object>> products() throws SQLException { try(Connection c=db.open()) { return new FinancialProduct(c).list(); } }
    public void openAccount(int id,String name,String identity,String phone,String mail) throws Exception {
        auditedVoid("OPEN_ACCOUNT",String.valueOf(id),"OPEN_ACCOUNT|"+id+"|"+name+"|"+phone+"|"+mail,()->{
            positive(id); contact(name,phone,mail);
            if(identity==null || !identity.matches("[0-9]{17}[0-9Xx]")) throw new IllegalArgumentException("Expected 18-character identity");
            transaction(c->{ one(new Client(c).insert(id,name,identity,phone,mail)); return null; });
        });
    }
    public void modify(int id,String name,String phone,String mail) throws Exception {
        auditedVoid("MODIFY_CLIENT",String.valueOf(id),"MODIFY|"+id+"|"+name+"|"+phone+"|"+mail,()->{
            positive(id); contact(name,phone,mail);
            transaction(c->{ lockClient(c,id); one(new Client(c).update(id,name,phone,mail)); return null; });
        });
    }
    public void closeAccount(int id) throws Exception {
        auditedVoid("CLOSE_ACCOUNT",String.valueOf(id),"CLOSE_ACCOUNT|"+id,()->{
            positive(id);
            transaction(c->{ lockClient(c,id);
                if(new BankCard(c).count(id)>0 || new FinancialAsset(c).count(id)>0)
                    throw new SQLException("Close cards and redeem available assets before closing account","P0001");
                one(new Client(c).delete(id)); return null; });
        });
    }
    public void openCard(String number,String type,int client) throws Exception {
        auditedVoid("OPEN_CARD",String.valueOf(number),"OPEN_CARD|"+number+"|"+type+"|"+client,()->{
            positive(client);
            if(number==null || !number.matches("[0-9]{16,30}")) throw new IllegalArgumentException("Expected 16-30 digit card number");
            if(!Arrays.asList("信用卡","储蓄卡").contains(type)) throw new IllegalArgumentException("Invalid card type");
            transaction(c->{ lockClient(c,client); one(new BankCard(c).insert(number,type,client));
                one(new AccountBalance(c).insert(number,0)); return null; });
        });
    }
    public void closeCard(String number,int client) throws Exception {
        auditedVoid("CLOSE_CARD",String.valueOf(number),"CLOSE_CARD|"+number+"|"+client,()->{
            positive(client);
            if(number==null || !number.matches("[0-9]{16,30}")) throw new IllegalArgumentException("Expected 16-30 digit card number");
            transaction(c->{ lockClient(c,client);
                if(DBUtils.query(c,"SELECT b_number FROM finance.bank_card WHERE b_number=? AND b_client_id=? FOR UPDATE",number,client).isEmpty())
                    throw new SQLException("Card does not exist or is not owned by this client","P0002");
                List<Map<String,Object>> balance=new AccountBalance(c).lock(number);
                if(!balance.isEmpty() && ((Number)balance.get(0).get("balance")).longValue()!=0)
                    throw new SQLException("Transfer the remaining balance before closing the card","P0001");
                new AccountBalance(c).delete(number);
                one(DBUtils.update(c,"DELETE FROM finance.bank_card WHERE b_number=? AND b_client_id=?",number,client)); return null; });
        });
    }
    public static final class Receipt {
        public final int assetId; public final boolean replay;
        Receipt(int id,boolean replay) { this.assetId=id; this.replay=replay; }
        @Override public String toString() { return "asset="+assetId+", replay="+replay; }
    }
    private static String digest(String payload) throws Exception {
        byte[] bytes=MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex=new StringBuilder(); for(byte b:bytes) hex.append(String.format("%02x",b&255)); return hex.toString();
    }
    private Receipt command(String request,String action,String payload,Work<Integer> body) throws Exception {
        return audited(action,String.valueOf(request),payload,()->commandBody(request,action,payload,body));
    }
    private Receipt commandBody(String request,String action,String payload,Work<Integer> body) throws Exception {
        if(request==null || !request.matches("[A-Za-z0-9_-]{1,80}")) throw new IllegalArgumentException("Invalid request ID");
        String hash=digest(payload);
        try(Connection c=db.open()) {
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED); c.setAutoCommit(false);
            try {
                try {
                    one(DBUtils.update(c,"INSERT INTO finance.command_request(request_id,action,payload_hash,result_code) VALUES(?,?,?,'PENDING')",request,action,hash));
                } catch(SQLException duplicate) {
                    if(!"23505".equals(duplicate.getSQLState())) throw duplicate;
                    c.rollback();
                    List<Map<String,Object>> rows=DBUtils.query(c,"SELECT action,payload_hash,result_id,result_code FROM finance.command_request WHERE request_id=?",request);
                    if(rows.size()!=1) throw new SQLException("Conflicting request is not visible; retry using the SAME request ID",duplicate);
                    Map<String,Object> row=rows.get(0);
                    if(!action.equals(row.get("action").toString().trim()) || !hash.equals(row.get("payload_hash").toString().trim()))
                        throw new SQLException("Request ID reused with different parameters","P0001");
                    if(!"SUCCESS".equals(row.get("result_code").toString().trim())) throw new SQLException("Request has no completed result","P0001");
                    c.commit(); return new Receipt(((Number)row.get("result_id")).intValue(),true);
                }
                int id=body.run(c);
                one(DBUtils.update(c,"UPDATE finance.command_request SET result_id=?,result_code='SUCCESS' WHERE request_id=?",id,request));
                c.commit(); return new Receipt(id,false);
            } catch(Exception e) { try { c.rollback(); } catch(SQLException rollback) { e.addSuppressed(rollback); } throw e; }
        }
    }
    public Receipt buy(String request,int asset,int client,int product,int quantity,java.sql.Date date) throws Exception {
        return buyForTest(request,asset,client,product,quantity,date,false);
    }
    // Package-private fault injection is used only by the acceptance test.
    Receipt buyForTest(String request,int asset,int client,int product,int quantity,java.sql.Date date,boolean fail) throws Exception {
        positive(asset); positive(client); positive(product); positive(quantity); Objects.requireNonNull(date,"purchase date");
        String payload="BUY|"+asset+"|"+client+"|"+product+"|"+quantity+"|"+date;
        return command(request,"BUY",payload,c->{
            lockClient(c,client);
            if(new FinancialProduct(c).byId(product).isEmpty()) throw new SQLException("Product does not exist","P0002");
            consumeQuota(c,product,quantity);
            one(new FinancialAsset(c).insert(asset,client,product,quantity,date));
            if(fail) throw new SQLException("Injected failure after asset insert","P0001");
            one(DBUtils.update(c,"INSERT INTO finance.transaction_event(request_id,action,asset_id,client_id,product_id,quantity,income) VALUES(?,'BUY',?,?,?,?,0)",request,asset,client,product,quantity));
            return asset;
        });
    }
    public Receipt redeem(String request,int asset,int client) throws Exception {
        positive(asset); positive(client);
        return command(request,"REDEEM","REDEEM|"+asset+"|"+client,c->{
            lockClient(c,client);
            List<Map<String,Object>> rows=DBUtils.query(c,"SELECT * FROM finance.financial_asset WHERE a_id=? AND a_client_id=? FOR UPDATE",asset,client);
            if(rows.isEmpty()) throw new SQLException("Asset does not exist or is not owned by this client","P0002");
            Map<String,Object> a=rows.get(0);
            if(!"可用".equals(a.get("a_status").toString().trim())) throw new SQLException("Frozen asset cannot be redeemed","P0001");
            one(new ProductQuota(c).addSold(((Number)a.get("a_product_id")).intValue(),-((Number)a.get("a_quantity")).longValue()));
            one(new FinancialAsset(c).delete(asset));
            one(DBUtils.update(c,"INSERT INTO finance.transaction_event(request_id,action,asset_id,client_id,product_id,quantity,income) VALUES(?,'REDEEM',?,?,?,?,?)",request,asset,client,a.get("a_product_id"),a.get("a_quantity"),a.get("a_income")));
            return asset;
        });
    }
    private static void card(String number) {
        if(number==null || !number.matches("[0-9]{16,30}")) throw new IllegalArgumentException("Expected 16-30 digit card number");
    }
    private static void consumeQuota(Connection c,int product,int quantity) throws SQLException {
        List<Map<String,Object>> quota=new ProductQuota(c).lock(product);
        if(quota.isEmpty()) throw new SQLException("Product quota is not configured","P0002");
        long total=((Number)quota.get(0).get("total_quota")).longValue(),sold=((Number)quota.get(0).get("sold_quota")).longValue();
        if(sold+quantity>total) throw new SQLException("Purchase exceeds the remaining product quota","P0001");
        one(new ProductQuota(c).addSold(product,quantity));
    }
    private static long lockBalance(Connection c,String number,Integer owner) throws SQLException {
        if(owner!=null && DBUtils.query(c,"SELECT b_number FROM finance.bank_card WHERE b_number=? AND b_client_id=?",number,owner).isEmpty())
            throw new SQLException("Card does not exist or is not owned by this client","P0002");
        List<Map<String,Object>> rows=new AccountBalance(c).lock(number);
        if(rows.isEmpty()) throw new SQLException("Card has no balance record","P0002");
        return ((Number)rows.get(0).get("balance")).longValue();
    }
    public Receipt deposit(String request,String number,int client,long amount) throws Exception {
        positive(client); card(number);
        if(amount<=0) throw new IllegalArgumentException("Deposit amount must be positive");
        return command(request,"DEPOSIT","DEPOSIT|"+number+"|"+client+"|"+amount,c->{
            lockClient(c,client);
            long after=lockBalance(c,number,client)+amount;
            one(new AccountBalance(c).set(number,after));
            return (int)new FundFlow(c).insert(number,"IN",amount,after,"DEPOSIT",request,null);
        });
    }
    public Receipt transfer(String request,String from,String to,int client,long amount) throws Exception {
        positive(client); card(from); card(to);
        if(from.equals(to)) throw new IllegalArgumentException("Transfer requires two different cards");
        if(amount<=0) throw new IllegalArgumentException("Transfer amount must be positive");
        return command(request,"TRANSFER","TRANSFER|"+from+"|"+to+"|"+client+"|"+amount,c->{
            lockClient(c,client);
            // Both cards must belong to the client; both balance rows are locked in card-number
            // order so opposite concurrent transfers cannot deadlock.
            String first=from.compareTo(to)<0?from:to,second=from.compareTo(to)<0?to:from;
            Map<String,Long> held=new LinkedHashMap<>();
            held.put(first,lockBalance(c,first,client));
            held.put(second,lockBalance(c,second,client));
            long source=held.get(from),target=held.get(to);
            if(source<amount) throw new SQLException("Insufficient balance for transfer","P0001");
            one(new AccountBalance(c).set(from,source-amount));
            one(new AccountBalance(c).set(to,target+amount));
            new FundFlow(c).insert(to,"IN",amount,target+amount,"TRANSFER",request,from);
            return (int)new FundFlow(c).insert(from,"OUT",amount,source-amount,"TRANSFER",request,to);
        });
    }
    public Receipt buyFromCard(String request,int asset,int client,int product,int quantity,java.sql.Date date,String number) throws Exception {
        positive(asset); positive(client); positive(product); positive(quantity); card(number);
        Objects.requireNonNull(date,"purchase date");
        return command(request,"BUY","BUY|"+asset+"|"+client+"|"+product+"|"+quantity+"|"+date+"|"+number,c->{
            lockClient(c,client);
            if(new FinancialProduct(c).byId(product).isEmpty()) throw new SQLException("Product does not exist","P0002");
            consumeQuota(c,product,quantity);
            long balance=lockBalance(c,number,client);
            if(balance<quantity) throw new SQLException("Insufficient card balance for purchase","P0001");
            one(new AccountBalance(c).set(number,balance-quantity));
            new FundFlow(c).insert(number,"OUT",quantity,balance-quantity,"BUY",request,null);
            one(new FinancialAsset(c).insert(asset,client,product,quantity,date));
            one(DBUtils.update(c,"INSERT INTO finance.transaction_event(request_id,action,asset_id,client_id,product_id,quantity,income) VALUES(?,'BUY',?,?,?,?,0)",request,asset,client,product,quantity));
            return asset;
        });
    }
    public Receipt redeemToCard(String request,int asset,int client,String number) throws Exception {
        positive(asset); positive(client); card(number);
        return command(request,"REDEEM","REDEEM|"+asset+"|"+client+"|"+number,c->{
            lockClient(c,client);
            List<Map<String,Object>> rows=DBUtils.query(c,"SELECT * FROM finance.financial_asset WHERE a_id=? AND a_client_id=? FOR UPDATE",asset,client);
            if(rows.isEmpty()) throw new SQLException("Asset does not exist or is not owned by this client","P0002");
            Map<String,Object> a=rows.get(0);
            if(!"可用".equals(a.get("a_status").toString().trim())) throw new SQLException("Frozen asset cannot be redeemed","P0001");
            int product=((Number)a.get("a_product_id")).intValue();
            long quantity=((Number)a.get("a_quantity")).longValue();
            List<Map<String,Object>> settled=DBUtils.query(c,"SELECT computed_income FROM finance.asset_income WHERE a_id=?",asset);
            long income=settled.isEmpty()?0:((Number)settled.get(0).get("computed_income")).longValue();
            long after=lockBalance(c,number,client)+quantity+income;
            one(new AccountBalance(c).set(number,after));
            new FundFlow(c).insert(number,"IN",quantity+income,after,"REDEEM",request,null);
            one(new ProductQuota(c).addSold(product,-quantity));
            new AssetIncome(c).delete(asset);
            one(new FinancialAsset(c).delete(asset));
            one(DBUtils.update(c,"INSERT INTO finance.transaction_event(request_id,action,asset_id,client_id,product_id,quantity,income) VALUES(?,'REDEEM',?,?,?,?,?)",request,asset,client,product,quantity,income));
            return asset;
        });
    }
    public Receipt settle(String request,int asset,int client,java.sql.Date settleDate) throws Exception {
        positive(asset); positive(client); Objects.requireNonNull(settleDate,"settlement date");
        return command(request,"SETTLE","SETTLE|"+asset+"|"+client+"|"+settleDate,c->{
            lockClient(c,client);
            List<Map<String,Object>> rows=DBUtils.query(c,"SELECT * FROM finance.financial_asset WHERE a_id=? AND a_client_id=? FOR UPDATE",asset,client);
            if(rows.isEmpty()) throw new SQLException("Asset does not exist or is not owned by this client","P0002");
            Map<String,Object> a=rows.get(0);
            int product=((Number)a.get("a_product_id")).intValue();
            List<Map<String,Object>> rate=DBUtils.query(c,"SELECT annual_rate_bp FROM finance.product_rate WHERE p_id=?",product);
            if(rate.isEmpty()) throw new SQLException("Product has no configured annual rate","P0002");
            int bp=((Number)rate.get(0).get("annual_rate_bp")).intValue();
            LocalDate bought=LocalDate.parse(a.get("a_purchase_time").toString().substring(0,10)),until=settleDate.toLocalDate();
            if(until.isBefore(bought)) throw new SQLException("Settlement date precedes the purchase date","P0001");
            int days=(int)ChronoUnit.DAYS.between(bought,until);
            long income=((Number)a.get("a_quantity")).longValue()*bp*days/(365L*10000L);
            new AssetIncome(c).delete(asset);
            one(new AssetIncome(c).insert(asset,client,product,settleDate,days,bp,income));
            return asset;
        });
    }
    public Receipt freeze(String request,int asset,int client) throws Exception { return status(request,"FREEZE",asset,client,"可用","冻结"); }
    public Receipt unfreeze(String request,int asset,int client) throws Exception { return status(request,"UNFREEZE",asset,client,"冻结","可用"); }
    private Receipt status(String request,String action,int asset,int client,String from,String to) throws Exception {
        positive(asset); positive(client);
        return command(request,action,action+"|"+asset+"|"+client,c->{
            lockClient(c,client);
            List<Map<String,Object>> rows=DBUtils.query(c,"SELECT a_status FROM finance.financial_asset WHERE a_id=? AND a_client_id=? FOR UPDATE",asset,client);
            if(rows.isEmpty()) throw new SQLException("Asset does not exist or is not owned by this client","P0002");
            if(!from.equals(rows.get(0).get("a_status").toString().trim())) throw new SQLException("Asset is not in status "+from,"P0001");
            one(DBUtils.update(c,"UPDATE finance.financial_asset SET a_status=? WHERE a_id=?",to,asset));
            return asset;
        });
    }
    public List<Map<String,Object>> balances(int client) throws SQLException {
        positive(client); try(Connection c=db.open()) { return new AccountBalance(c).byClient(client); }
    }
    public List<Map<String,Object>> flows(int client) throws SQLException {
        positive(client); try(Connection c=db.open()) { return new FundFlow(c).byClient(client); }
    }
    public List<Map<String,Object>> incomes(int client) throws SQLException {
        positive(client); try(Connection c=db.open()) { return new AssetIncome(c).byClient(client); }
    }
    public List<Map<String,Object>> quotas() throws SQLException {
        try(Connection c=db.open()) { return new ProductQuota(c).list(); }
    }
    public List<Map<String,Object>> events(int client) throws SQLException {
        positive(client);
        try(Connection c=db.open()) { return DBUtils.query(c,"SELECT * FROM finance.transaction_event WHERE client_id=? ORDER BY event_time,request_id",client); }
    }
    public List<Map<String,Object>> audits(int limit) throws SQLException {
        if(limit<=0 || limit>500) throw new IllegalArgumentException("Audit limit must be 1-500");
        try(Connection c=db.open()) { return new AuditLog(c).recent(limit); }
    }
}

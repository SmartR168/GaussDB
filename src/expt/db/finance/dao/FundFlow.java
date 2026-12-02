package expt.db.finance.dao;
import expt.db.finance.DBUtils;
import java.sql.*;
import java.util.*;

public final class FundFlow {
    private final Connection c;
    public FundFlow(Connection c) { this.c=c; }
    public long insert(String number,String direction,long amount,long balanceAfter,String refAction,String request,String counterparty) throws SQLException {
        List<Map<String,Object>> rows=DBUtils.query(c,"INSERT INTO finance.fund_flow(b_number,direction,amount,balance_after,ref_action,request_id,counterparty)"
            +" VALUES(?,?,?,?,?,?,?) RETURNING flow_id",number,direction,amount,balanceAfter,refAction,request,counterparty);
        if(rows.size()!=1) throw new SQLException("Expected one fund flow row","P0002");
        return ((Number)rows.get(0).get("flow_id")).longValue();
    }
    public List<Map<String,Object>> byCard(String number) throws SQLException {
        return DBUtils.query(c,"SELECT flow_id,b_number,direction,amount,balance_after,ref_action,request_id,counterparty,flow_time"
            +" FROM finance.fund_flow WHERE b_number=? ORDER BY flow_id",number);
    }
    public List<Map<String,Object>> byClient(int client) throws SQLException {
        return DBUtils.query(c,"SELECT f.flow_id,f.b_number,f.direction,f.amount,f.balance_after,f.ref_action,f.request_id,f.flow_time"
            +" FROM finance.fund_flow f JOIN finance.bank_card b ON b.b_number=f.b_number WHERE b.b_client_id=? ORDER BY f.flow_id",client);
    }
}

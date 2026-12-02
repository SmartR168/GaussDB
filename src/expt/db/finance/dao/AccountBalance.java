package expt.db.finance.dao;
import expt.db.finance.DBUtils;
import java.sql.*;
import java.util.*;

public final class AccountBalance {
    private final Connection c;
    public AccountBalance(Connection c) { this.c=c; }
    public List<Map<String,Object>> byCard(String number) throws SQLException {
        return DBUtils.query(c,"SELECT * FROM finance.account_balance WHERE b_number=?",number);
    }
    public List<Map<String,Object>> lock(String number) throws SQLException {
        return DBUtils.query(c,"SELECT b_number,balance FROM finance.account_balance WHERE b_number=? FOR UPDATE",number);
    }
    public List<Map<String,Object>> byClient(int client) throws SQLException {
        return DBUtils.query(c,"SELECT b.b_number,b.b_type,a.balance,a.updated_at FROM finance.bank_card b"
            +" LEFT JOIN finance.account_balance a ON a.b_number=b.b_number WHERE b.b_client_id=? ORDER BY b.b_number",client);
    }
    public int insert(String number,long balance) throws SQLException {
        return DBUtils.update(c,"INSERT INTO finance.account_balance(b_number,balance) VALUES(?,?)",number,balance);
    }
    public int set(String number,long balance) throws SQLException {
        return DBUtils.update(c,"UPDATE finance.account_balance SET balance=?,updated_at=CURRENT_TIMESTAMP WHERE b_number=?",balance,number);
    }
    public int delete(String number) throws SQLException {
        return DBUtils.update(c,"DELETE FROM finance.account_balance WHERE b_number=?",number);
    }
}

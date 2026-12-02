package expt.db.finance.dao;
import expt.db.finance.DBUtils;
import java.sql.*;
import java.util.*;

public final class AuditLog {
    private final Connection c;
    public AuditLog(Connection c) { this.c=c; }
    public int insert(String actor,String action,String target,String hash,String result,String state) throws SQLException {
        return DBUtils.update(c,"INSERT INTO finance.audit_log(actor,action,target,payload_hash,result_code,sql_state)"
            +" VALUES(?,?,?,?,?,?)",actor,action,target,hash,result,state);
    }
    public List<Map<String,Object>> recent(int limit) throws SQLException {
        return DBUtils.query(c,"SELECT audit_id,actor,action,target,result_code,sql_state,logged_at"
            +" FROM finance.audit_log ORDER BY audit_id DESC LIMIT ?",limit);
    }
    public List<Map<String,Object>> byAction(String action) throws SQLException {
        return DBUtils.query(c,"SELECT audit_id,actor,action,target,result_code,sql_state,logged_at"
            +" FROM finance.audit_log WHERE action=? ORDER BY audit_id",action);
    }
}

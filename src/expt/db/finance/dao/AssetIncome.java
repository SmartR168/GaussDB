package expt.db.finance.dao;
import expt.db.finance.DBUtils;
import java.sql.*;
import java.util.*;

public final class AssetIncome {
    private final Connection c;
    public AssetIncome(Connection c) { this.c=c; }
    public int delete(int asset) throws SQLException {
        return DBUtils.update(c,"DELETE FROM finance.asset_income WHERE a_id=?",asset);
    }
    public int insert(int asset,int client,int product,java.sql.Date settle,int days,int rate,long income) throws SQLException {
        return DBUtils.update(c,"INSERT INTO finance.asset_income(a_id,a_client_id,a_product_id,settle_date,held_days,annual_rate_bp,computed_income)"
            +" VALUES(?,?,?,?,?,?,?)",asset,client,product,settle,days,rate,income);
    }
    public List<Map<String,Object>> byClient(int client) throws SQLException {
        return DBUtils.query(c,"SELECT a_id,a_product_id,settle_date,held_days,annual_rate_bp,computed_income,settled_at"
            +" FROM finance.asset_income WHERE a_client_id=? ORDER BY a_id",client);
    }
    public List<Map<String,Object>> list() throws SQLException {
        return DBUtils.query(c,"SELECT * FROM finance.asset_income ORDER BY a_id");
    }
}

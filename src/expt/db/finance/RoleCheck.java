package expt.db.finance;
import java.io.Console;
import java.sql.*;
import java.util.*;

public final class RoleCheck {
    private static final String READER="finance_reader",AUDITOR="finance_auditor",OPERATOR="finance_operator";
    private static final String[] BUSINESS={"client","bank_card","financial_product","financial_asset"};
    private static final String[] AUDIT={"command_request","transaction_event","audit_log","fund_flow"};
    private static void sql(Connection c,String statement) throws SQLException {
        try(Statement s=c.createStatement()) { s.setQueryTimeout(45); s.execute(statement); }
    }
    private static void quiet(Connection c,String statement) {
        try { sql(c,statement); } catch(SQLException ignored) { }
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=1) throw new IllegalArgumentException("RoleCheck IP");
        String host=Provision.host(args[0]); Console console=System.console();
        if(console==null) throw new IllegalStateException("Interactive terminal required");
        char[] root=Provision.secret(console,"Database password for root"),dev=null,test=null;
        try {
            dev=Provision.secret(console,"Existing password for db_dev");
            test=Provision.secret(console,"Existing password for test");
            final char[] credential=test;
            try(Connection admin=Provision.connect(host,"finance","root",root);
                Connection owner=Provision.connect(host,"finance","db_dev",dev)) {
                for(String role:new String[]{READER,AUDITOR,OPERATOR}) { quiet(admin,"REVOKE "+role+" FROM test"); quiet(admin,"DROP ROLE "+role); }
                for(String role:new String[]{READER,AUDITOR,OPERATOR}) sql(admin,"CREATE ROLE "+role+" PASSWORD DISABLE");
                System.out.println("ROLES_CREATED "+READER+", "+AUDITOR+", "+OPERATOR);
                try {
                    sql(owner,"GRANT USAGE ON SCHEMA finance TO "+READER+","+AUDITOR+","+OPERATOR);
                    for(String table:BUSINESS) {
                        sql(owner,"GRANT SELECT ON finance."+table+" TO "+READER);
                        sql(owner,"GRANT SELECT,INSERT,UPDATE,DELETE ON finance."+table+" TO "+OPERATOR);
                    }
                    for(String table:AUDIT) sql(owner,"GRANT SELECT ON finance."+table+" TO "+AUDITOR);
                    DBUtils.print(DBUtils.query(owner,"SELECT grantee,table_name,privilege_type FROM information_schema.role_table_grants"
                        +" WHERE grantee IN (?,?,?) ORDER BY grantee,table_name,privilege_type",READER,AUDITOR,OPERATOR));

                    System.out.println("ROLE_STAGE_1 test without any business role");
                    try(Connection c=Provision.connect(host,"finance","test",credential)) {
                        Checks.rejects(()->DBUtils.query(c,"SELECT count(*) FROM finance.client"),"42501","Role test: no business role denies client");
                    }
                    sql(admin,"GRANT "+READER+" TO test");
                    System.out.println("ROLE_STAGE_2 test holds "+READER);
                    try(Connection c=Provision.connect(host,"finance","test",credential)) {
                        Checks.that(DBUtils.number(c,"SELECT count(*) FROM finance.client")==10,"Role reader can read business data");
                        Checks.rejects(()->DBUtils.query(c,"SELECT count(*) FROM finance.audit_log"),"42501","Role reader cannot read the audit log");
                        Checks.rejects(()->DBUtils.update(c,"UPDATE finance.client SET c_name=c_name WHERE c_id=1"),"42501","Role reader cannot modify business data");
                    }
                    sql(admin,"REVOKE "+READER+" FROM test"); sql(admin,"GRANT "+AUDITOR+" TO test");
                    System.out.println("ROLE_STAGE_3 test holds "+AUDITOR);
                    try(Connection c=Provision.connect(host,"finance","test",credential)) {
                        Checks.that(DBUtils.number(c,"SELECT count(*) FROM finance.audit_log")>=0,"Role auditor can read the audit log");
                        Checks.rejects(()->DBUtils.query(c,"SELECT count(*) FROM finance.client"),"42501","Role auditor cannot read business data");
                    }
                    sql(admin,"REVOKE "+AUDITOR+" FROM test"); sql(admin,"GRANT "+OPERATOR+" TO test");
                    System.out.println("ROLE_STAGE_4 test holds "+OPERATOR);
                    try(Connection c=Provision.connect(host,"finance","test",credential)) {
                        c.setAutoCommit(false);
                        try {
                            Checks.that(DBUtils.update(c,"UPDATE finance.client SET c_name=c_name WHERE c_id=1")==1,"Role operator can modify business data");
                            Checks.rejects(()->DBUtils.query(c,"SELECT count(*) FROM finance.audit_log"),"42501","Role operator cannot read the audit log");
                        } finally { c.rollback(); }
                    }
                } finally {
                    sql(admin,"REVOKE "+OPERATOR+" FROM test");
                    for(String role:new String[]{READER,AUDITOR,OPERATOR}) {
                        for(String table:BUSINESS) quiet(owner,"REVOKE ALL ON finance."+table+" FROM "+role);
                        for(String table:AUDIT) quiet(owner,"REVOKE ALL ON finance."+table+" FROM "+role);
                        quiet(owner,"REVOKE USAGE ON SCHEMA finance FROM "+role);
                    }
                    for(String role:new String[]{READER,AUDITOR,OPERATOR}) quiet(admin,"DROP ROLE "+role);
                    System.out.println("ROLES_DROPPED; test holds no residual business role");
                }
                DBUtils.print(DBUtils.query(owner,"SELECT grantee,table_name,privilege_type FROM information_schema.role_table_grants"
                    +" WHERE grantee='test' ORDER BY table_name,privilege_type"));
            }
            System.out.println("ROLE_CHECKS_PASSED="+Checks.total());
        } finally {
            Arrays.fill(root,'\0'); if(dev!=null) Arrays.fill(dev,'\0'); if(test!=null) Arrays.fill(test,'\0');
        }
    }
}

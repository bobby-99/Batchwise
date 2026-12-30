package com.batchwise;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntFunction;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProcurementTest {
    static final PostgreSQLContainer pg=new PostgreSQLContainer("postgres:18-alpine");
    static final String password=UUID.randomUUID().toString();
    static final JsonMapper json=new JsonMapper();
    static final HttpClient http=HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    static JdbcTemplate admin;
    @LocalServerPort int port;
    UUID seller,other,buyer;
    String buy,sell,stranger,outsider;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry props) {
        pg.start();
        admin=new JdbcTemplate(new DriverManagerDataSource(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword()));
        for (String role:List.of("bw_app","bw_auth","bw_consumer","bw_publisher"))
            admin.execute("create role "+role+" login password '"+password+"'");
        props.add("DEMO_ENABLED",()->"true");
        props.add("DB_URL",pg::getJdbcUrl);
        props.add("MIGRATOR",pg::getUsername);
        props.add("MIGRATOR_PASSWORD",pg::getPassword);
        props.add("APP_PASSWORD",()->password);
        props.add("AUTH_PASSWORD",()->password);
        props.add("JWT_KEY",()->Base64.getEncoder().encodeToString(password.getBytes()));
    }

    @BeforeAll
    void setup() throws Exception {
        String hash=new BCryptPasswordEncoder(4).encode(password);
        buyer=account("one","BUYER",hash);
        seller=account("two","SELLER",hash);
        other=account("three","SELLER",hash);
        account("four","BUYER",hash);
        buy=token(login("one"));
        sell=token(login("two"));
        stranger=token(login("three"));
        outsider=token(login("four"));
    }

    UUID account(String name,String role,String hash) {
        UUID id=UUID.randomUUID();
        admin.update("insert into org values(?,?,?)",id,name,role.equals("BUYER")?"PHARMACY":"DISTRIBUTOR");
        admin.update("insert into account values(?,?,?,?,?)",UUID.randomUUID(),id,name+"@fake.test",hash,role);
        return id;
    }

    HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:"+port+path)).timeout(Duration.ofSeconds(60));
    }

    HttpResponse<String> send(HttpRequest.Builder req) throws Exception {
        return http.send(req.build(),HttpResponse.BodyHandlers.ofString());
    }

    String expect(int code,HttpResponse<String> r) {
        assertEquals(code,r.statusCode(),r.body());
        return r.body();
    }

    String field(String data,String name) { return json.readTree(data).get(name).asString(); }
    String token(HttpResponse<String> r) { return field(expect(200,r),"accessToken"); }
    String cookie(HttpResponse<String> r,String name) {
        return r.headers().allValues("Set-Cookie").stream().filter(s->s.startsWith(name+"="))
            .findFirst().orElseThrow().split(";")[0];
    }

    HttpResponse<String> auth(String path,String body,String refresh) throws Exception {
        var csrf=send(request("/auth/csrf"));
        return send(request("/auth/"+path).header("Cookie",cookie(csrf,"XSRF-TOKEN")+"; "+refresh)
            .header("X-XSRF-TOKEN",field(expect(200,csrf),"token")).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    HttpResponse<String> login(String name) throws Exception {
        return auth("login",json.writeValueAsString(Map.of("email",name+"@fake.test","password",password)),"");
    }

    HttpResponse<String> api(String jwt,String path,String key,String body) throws Exception {
        var req=request(path).header("Authorization","Bearer "+jwt);
        if (key!=null) req.header("Idempotency-Key",key);
        if (body!=null) req.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        return send(req);
    }

    UUID product() {
        UUID sku=UUID.randomUUID();
        admin.update("insert into product values(?,'Fake')",sku);
        return sku;
    }

    UUID lot(UUID sku,int days,String status,int units) {
        UUID id=UUID.randomUUID();
        admin.update("""
            insert into batch(id,owner_id,product_id,number,expiry,status,on_hand)
            values(?,?,?,?,(now() at time zone 'Asia/Kolkata')::date+?,?,?)
            """,id,seller,sku,id.toString(),days,status,units);
        return id;
    }

    String body(UUID sku,int units) {
        return json.writeValueAsString(Map.of("sellerId",seller,"lines",List.of(Map.of("productId",sku,"units",units))));
    }

    List<HttpResponse<String>> race(int n,IntFunction<String> keys,String body) throws Exception {
        var ready=new CountDownLatch(n);
        try (var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<HttpResponse<String>>> calls=new ArrayList<>();
            for (int i=0;i<n;i++) {
                String key=keys.apply(i);
                calls.add(pool.submit(()->{
                    ready.countDown();
                    assertTrue(ready.await(30,TimeUnit.SECONDS));
                    return api(buy,"/orders",key,body);
                }));
            }
            List<HttpResponse<String>> results=new ArrayList<>();
            for (var call:calls) results.add(call.get());
            return results;
        }
    }

    long count(String sql,Object... args) { return admin.queryForObject(sql,Long.class,args); }

    String pick(UUID lot,int units) {
        return json.writeValueAsString(Map.of("lines",List.of(Map.of("batchId",lot,"units",units))));
    }

    @Test void concurrentDispatch() throws Exception {
        UUID sku=product(),batch=lot(sku,5,"ACTIVE",8);
        String id=field(expect(200,api(buy,"/orders","split",body(sku,8))),"id");
        String path="/orders/"+id+"/shipments";
        expect(404,api(stranger,path,"other",pick(batch,3)));
        var start=new CyclicBarrier(8);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Integer>> results=new ArrayList<>();
            for(int i=0;i<8;i++) results.add(pool.submit(()->{
                start.await();
                return api(sell,path,UUID.randomUUID().toString(),pick(batch,3)).statusCode();
            }));
            int success=0;
            for(var f:results) {
                int code=f.get();
                if(code==200) success++;
                else assertEquals(409,code);
            }
            assertEquals(2,success);
        }
        assertEquals(6,count("select sum(units) from shipment_line where batch_id=?",batch));
        admin.update("update purchase_order set deadline=now() where id=?",UUID.fromString(id));
        expect(404,api(stranger,"/orders/"+id+"/close","foreign",""));
        expect(200,api(sell,"/orders/"+id+"/close","close",""));
        assertEquals(0,count("select reserved from batch where id=?",batch));
        assertEquals(2,count("select on_hand from batch where id=?",batch));
    }

    @Test void receiveOnce() throws Exception {
        UUID sku=product(),batch=lot(sku,3,"ACTIVE",4);
        String order=field(expect(200,api(buy,"/orders","goods",body(sku,4))),"id");
        String path="/orders/"+order+"/shipments";
        for(int i=0;i<2;i++) {
            String sid=field(expect(200,api(sell,path,"goods"+i,pick(batch,2))),"shipmentId");
            String endpoint=path+"/"+sid+"/receive";
            expect(404,api(outsider,endpoint,"wrong"+i,""));
            expect(403,api(sell,endpoint,"supplier"+i,""));
            String result=expect(200,api(buy,endpoint,"confirm"+i,""));
            assertEquals(result,expect(200,api(buy,endpoint,"confirm"+i,"")));
            expect(409,api(buy,endpoint,"duplicate"+i,""));
        }
        assertEquals(4,count("""
            select d.on_hand from batch d join batch s on s.id=d.source_batch_id
            where d.owner_id=? and s.id=? and d.expiry=s.expiry and d.number=s.number
            """,buyer,batch));
    }

    @Test void recallRaces() throws Exception {
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            for(int i=0;i<12;i++) {
                UUID sku=product(),batch=lot(sku,7,"ACTIVE",3);
                String id=field(expect(200,api(buy,"/orders","trace"+i,body(sku,3))),"id");
                String path="/orders/"+id+"/shipments";
                String sid=field(expect(200,api(sell,path,"trace"+i,pick(batch,1))),"shipmentId");
                var gate=new CyclicBarrier(3);
                var ship=pool.submit(()->{
                    gate.await();
                    return api(sell,path,"more"+id,pick(batch,1)).statusCode();
                });
                var receive=pool.submit(()->{
                    gate.await();
                    return api(buy,path+"/"+sid+"/receive","accept"+id,"");
                });
                gate.await();
                expect(200,api(sell,"/batches/"+batch+"/RECALLED",null,""));
                expect(200,receive.get());
                int code=ship.get();
                assertTrue(code==200||code==409);
                assertEquals(1,count("select on_hand from batch where source_batch_id=? and status='RECALLED'",batch));
                assertEquals(1,count("select received from recall_trace where batch_id=? and recipient=?",batch,buyer));
                assertEquals(code==200?1:0,count("select in_transit from recall_trace where batch_id=?",batch));
                assertTrue(expect(200,api(buy,"/orders/"+id,null,null)).contains("\"recall_blocked\":true"));
                String ack="/recalls/"+batch+"/acknowledge";
                expect(404,api(outsider,ack,null,""));
                expect(200,api(buy,ack,null,""));
                expect(200,api(buy,ack,null,""));
                assertEquals(1,count("select count(*) from outbox where subject=? and kind='recall.acknowledged'",batch));
                assertEquals(1,count("select count(*) from recall_recipient where batch_id=? and acknowledged is not null",batch));
                expect(200,api(buy,"/orders/"+id+"/cancel","drop"+i,""));
            }
        }
        assertEquals("[]",expect(200,api(outsider,"/recalls",null,null)));
        assertEquals("[]",expect(200,api(stranger,"/recalls",null,null)));
        assertFalse(expect(200,api(sell,"/recalls",null,null)).equals("[]"));
    }

    @Test void durableNotifications() throws Exception {
        try(var rabbit=new org.testcontainers.containers.GenericContainer<>("rabbitmq:4-alpine")
                .withEnv("RABBITMQ_DEFAULT_USER","worker").withEnv("RABBITMQ_DEFAULT_PASS",password)
                .withExposedPorts(5672).waitingFor(org.testcontainers.containers.wait.strategy.Wait.forListeningPort())) {
            rabbit.start();
            String uri="amqp://worker:"+password+"@"+rabbit.getHost()+":"+rabbit.getMappedPort(5672);
            UUID batch=lot(product(),2,"ACTIVE",3);
            UUID event=admin.queryForObject("select id from outbox where subject=?",UUID.class,batch);
            admin.update("update outbox set created=now()-interval '1 day' where id=?",event);
            assertEquals(0,rabbit.execInContainer("rabbitmqctl","stop_app").getExitCode());
            var relay=new com.batchwise.messaging.Relay(pg.getJdbcUrl(),password,password,uri);
            try {
                relay.tick();
                assertEquals(1,count("select count(*) from outbox where id=? and published is null",event));
                assertEquals(0,rabbit.execInContainer("rabbitmqctl","start_app").getExitCode());
                relay.tick();
                org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(20)).until(
                    ()->count("select count(*) from notification where event_id=?",event)==1);
                assertEquals(1,count("select count(*) from outbox where id=? and published is not null",event));
                var factory=new com.rabbitmq.client.ConnectionFactory();
                factory.setUri(uri);
                try(var conn=factory.newConnection();var channel=conn.createChannel()) {
                    for(String msg:List.of("1:"+event,"bad"))
                        channel.basicPublish("",com.batchwise.messaging.Relay.QUEUE,null,msg.getBytes());
                    org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(20)).until(
                        ()->channel.messageCount(com.batchwise.messaging.Relay.DEAD)==1);
                }
                assertEquals(1,count("select count(*) from notification where event_id=?",event));
                assertTrue(expect(200,api(sell,"/notifications",null,null)).contains(batch.toString()));
                assertEquals("[]",expect(200,api(stranger,"/notifications",null,null)));
                assertFalse(admin.queryForObject("select has_table_privilege('bw_consumer','batch','select')",Boolean.class));
            } finally { relay.close(); }
        }
    }

    @Test void visibility() throws Exception {
        UUID batch=lot(product(),1,"ACTIVE",5);
        var response=api(sell,"/expiry-risk?size=100",null,null);
        assertTrue(expect(200,response).contains(batch.toString()));
        assertTrue(response.headers().firstValue("X-Correlation-ID").isPresent());
        assertEquals("[]",expect(200,api(stranger,"/expiry-risk",null,null)));
        expect(200,api(sell,"/batches/"+batch+"/QUARANTINED",null,""));
        assertEquals(1,count("""
            select count(*) from audit_log where after_row->>'id'=? and org_id=? and actor_id is not null
            and before_row->>'status'='ACTIVE' and after_row->>'status'='QUARANTINED'
            """,batch.toString(),seller));
        for(String role:List.of("bw_app","bw_auth","bw_consumer","bw_publisher"))
            for(String table:List.of("audit_log","outbox"))
                assertFalse(admin.queryForObject("select has_table_privilege(?,?,'select,insert,update,delete')",
                    Boolean.class,role,table));
    }

    @Test void demoIsolation() throws Exception {
        String pharmacy=token(auth("demo/BUYER","",""));
        String supplier=token(auth("demo/SELLER","",""));
        String demoSeller=field(expect(200,api(supplier,"/me",null,null)),"org");
        assertFalse(expect(200,api(pharmacy,"/distributors",null,null)).contains(seller.toString()));
        assertFalse(expect(200,api(buy,"/distributors",null,null)).contains(demoSeller));
        UUID sku=product(),batch=lot(sku,5,"ACTIVE",10);
        expect(409,api(pharmacy,"/orders","escape",body(sku,2)));
        expect(409,api(supplier,"/batches/"+batch+"/RECALLED",null,""));
        expect(403,api(buy,"/demo/reset",null,""));
        String sample=body(UUID.fromString("facade00-0000-4000-8000-000000000001"),1)
            .replace(seller.toString(),demoSeller);
        expect(409,api(buy,"/orders","enter",sample));
        expect(200,api(pharmacy,"/orders","sample",sample));
        expect(204,api(supplier,"/demo/reset",null,""));
        expect(401,api(pharmacy,"/me",null,null));
        assertEquals(10,count("select on_hand from batch where id=? and reserved=0 and status='ACTIVE'",batch));
        assertFalse(expect(200,api(token(auth("demo/SELLER","","")),"/me",null,null)).contains(demoSeller));
        for(int i=0;i<16;i++) expect(200,auth("demo/BUYER","",""));
        expect(429,auth("demo/BUYER","",""));
    }

    @Test void functionAndTableGrants() {
        Map<String,Set<String>> permissions=Map.of(
            "bw_app",Set.of("identity_info","tenant","directory","receive","mark","reserve","finish",
                "expire_one","dispatch","confirm_receipt","acknowledge","recall_flag","is_demo","reset_demo","history"),
            "bw_auth",Set.of("demo_account","open_challenge"),
            "bw_publisher",Set.of("confirmed","claim_events","lag_seconds"),
            "bw_consumer",Set.of("deliver"));
        for(var role:permissions.entrySet()) {
            var names=admin.queryForList("""
                select p.proname from pg_proc p where p.pronamespace='public'::regnamespace
                and p.prosecdef and has_function_privilege(?,p.oid,'execute')
                """,String.class,role.getKey());
            assertEquals(role.getValue(),new HashSet<>(names),role.getKey());
            for(String table:List.of("shipment","shipment_line","recall_recipient","notification",
                                      "outbox","audit_log","demo_scenario")) {
                assertFalse(admin.queryForObject("select has_table_privilege(?,?,'insert,update,delete,truncate')",
                        Boolean.class,role.getKey(),table));
                boolean visible=role.getKey().equals("bw_app") &&
                    Set.of("shipment","shipment_line","recall_recipient","notification").contains(table);
                assertEquals(visible,admin.queryForObject("select has_table_privilege(?,?,'select')",
                    Boolean.class,role.getKey(),table));
            }
        }
        assertEquals(0,count("""
            select count(*) from pg_proc where pronamespace='public'::regnamespace and prosecdef
            and not coalesce(proconfig @> array['search_path=pg_catalog, public, pg_temp'],false)
            """));
    }

    @Test void foreignCommandsDeniedInSql() throws Exception {
        UUID sku=product(),batch=lot(sku,10,"ACTIVE",3);
        String id=field(expect(200,api(buy,"/orders","intrusion",body(sku,3))),"id");
        String sid=field(expect(200,api(sell,"/orders/"+id+"/shipments","intrusion",pick(batch,1))),"shipmentId");
        for(String jwt:List.of(outsider,stranger)) {
            String cap=field(new String(Base64.getUrlDecoder().decode(jwt.split("[.]")[1])),"cap");
            try(var conn=java.sql.DriverManager.getConnection(pg.getJdbcUrl(),"bw_app",password)) {
                conn.setAutoCommit(false);
                var db=new JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(conn,true));
                for(String command:List.of("dispatch('"+id+"',gen_random_uuid(),null)",
                    "confirm_receipt('"+id+"','"+sid+"')","finish('"+id+"','CANCELLED')",
                    "mark('"+batch+"','RECALLED')","acknowledge('"+batch+"')","reset_demo()")) {
                    db.queryForObject("select set_config('bw.cap',?,true)",String.class,cap);
                    assertEquals(0,db.queryForObject("select count(*) from shipment where id=?",Integer.class,UUID.fromString(sid)));
                    assertEquals(0,db.queryForObject("select count(*) from shipment_line where shipment_id=?",Integer.class,UUID.fromString(sid)));
                    assertThrows(org.springframework.dao.DataAccessException.class,()->db.execute("select "+command));
                    conn.rollback();
                }
            }
        }
        assertEquals(2,count("select reserved from batch where id=?",batch));
        assertEquals(0,count("select count(*) from batch where source_batch_id=?",batch));
    }

    @Test void isolatedRuns() throws Exception {
        var first=expect(200,auth("challenge","",""));
        var next=expect(200,auth("challenge","",""));
        var sku=UUID.fromString("facade00-0000-4000-8000-000000000001");
        String payload=body(sku,5).replace(seller.toString(),field(first,"sellerId"));
        expect(409,api(field(next,"buyer"),"/orders","cross",payload));
        expect(409,api(buy,"/orders","foreign-run",payload));
        String id=field(expect(200,api(field(first,"buyer"),"/orders","own",payload)),"id");
        expect(404,api(field(first,"other"),"/orders/"+id,null,null));
        expect(404,api(field(next,"seller"),"/orders/"+id,null,null));
        assertTrue(expect(200,api(field(first,"buyer"),"/audit",null,null)).contains(id));
        assertFalse(expect(200,api(field(next,"buyer"),"/audit",null,null)).contains(id));
        expect(401,send(request("/audit")));
        admin.update("update challenge_run set writes=150 where supplier=?",UUID.fromString(field(first,"sellerId")));
        expect(429,api(field(first,"buyer"),"/orders","limit",payload));
        assertEquals(5,count("select reserved from batch where owner_id=?",UUID.fromString(field(first,"sellerId"))));
    }

    @Test void lastFifty() throws Exception {
        UUID sku=product(),id=lot(sku,2,"ACTIVE",50);
        var results=race(100,i->"race"+i,body(sku,1));
        assertEquals(50,results.stream().filter(r->r.statusCode()==200).count());
        assertEquals(50,results.stream().filter(r->r.statusCode()==409).count());
        assertEquals(50,count("select reserved from batch where id=?",id));
        assertEquals(50,count("select sum(reserved_delta) from ledger where batch_id=?",id));
        assertEquals(50,count("select count(*) from order_line where product_id=?",sku));
    }

    @Test void retries() throws Exception {
        UUID sku=product(),id=lot(sku,5,"ACTIVE",100);
        var results=race(24,i->"same",body(sku,2));
        String first=expect(200,results.getFirst());
        for(var result:results) assertEquals(first,expect(200,result));
        assertEquals(first,expect(200,api(buy,"/orders","same",body(sku,2))));
        expect(409,api(buy,"/orders","same",body(sku,1)));
        assertEquals(2,count("select reserved from batch where id=?",id));
        assertEquals(1,count("select count(*) from order_line where product_id=?",sku));
    }

    @Test void rollback() throws Exception {
        UUID sku=product(),id=lot(sku,2,"ACTIVE",1);
        long orders=count("select count(*) from purchase_order");
        expect(409,api(buy,"/orders","short",body(sku,2)));
        assertEquals(orders,count("select count(*) from purchase_order"));
        assertEquals(0,count("select count(*) from request_key where key='short'"));
        assertEquals(0,count("select reserved from batch where id=?",id));
        assertEquals(1,count("select count(*) from ledger where batch_id=?",id));
        assertEquals(0,count("select count(*) from allocation where batch_id=?",id));
        expect(200,api(buy,"/orders","short",body(sku,1)));
    }

    @Test void fefoAndShipment() throws Exception {
        UUID sku=product();
        lot(sku,-1,"ACTIVE",20);
        lot(sku,1,"QUARANTINED",20);
        lot(sku,2,"RECALLED",20);
        UUID later=lot(sku,10,"ACTIVE",6),early=lot(sku,4,"ACTIVE",3);
        String order=field(expect(200,api(buy,"/orders","pick",body(sku,4))),"id");
        assertEquals(3,count("select reserved from batch where id=?",early));
        assertEquals(1,count("select reserved from batch where id=?",later));
        String path="/orders/"+order+"/ship";
        expect(403,api(buy,path,"wrong",""));
        String result=expect(200,api(sell,path,"send",""));
        assertEquals(result,expect(200,api(sell,path,"send","")));
        expect(409,api(sell,path,"again",""));
        expect(409,api(buy,"/orders/"+order+"/cancel","late",""));
        assertEquals(0,count("select on_hand from batch where id=?",early));
        assertEquals(5,count("select on_hand from batch where id=?",later));
        assertEquals(0,count("select reserved from batch where id=?",later));
    }

    @Test void isolation() throws Exception {
        UUID sku=product(),lot=lot(sku,3,"ACTIVE",4);
        String order=field(expect(200,api(buy,"/orders","private",body(sku,1))),"id");
        String path="/orders/"+order;
        expect(404,api(outsider,path,null,null));
        expect(404,api(outsider,path+"/cancel","intrude",""));
        expect(404,api(stranger,path+"/ship","intrude",""));
        assertFalse(expect(200,api(buy,path,null,null)).contains("allocations"));
        assertTrue(expect(200,api(sell,path,null,null)).contains(lot.toString()));
        assertEquals("[]",expect(200,api(stranger,"/batches",null,null)));
        expect(409,api(stranger,"/batches/"+lot+"/RECALLED",null,""));
        String cap=field(new String(Base64.getUrlDecoder().decode(stranger.split("[.]")[1])),"cap");
        try (var conn=java.sql.DriverManager.getConnection(pg.getJdbcUrl(),"bw_app",password)) {
            conn.setAutoCommit(false);
            var sql=new JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(conn,true));
            sql.queryForObject("select set_config('bw.cap',?,true)",String.class,cap);
            assertEquals(other,sql.queryForObject("select tenant()",UUID.class));
            assertFalse(sql.queryForObject("select rolsuper or rolbypassrls from pg_roles where rolname=current_user",Boolean.class));
            for (String table:List.of("batch","ledger","purchase_order","allocation","order_line","request_key","shipment","shipment_line","recall_recipient","notification"))
                assertEquals(0,sql.queryForObject("select count(*) from "+table,Integer.class));
            assertEquals(0,sql.update("update request_key set result='bad' where key='private'"));
            assertThrows(org.springframework.dao.DataAccessException.class,
                ()->sql.update("update batch set reserved=0 where id=?",lot));
            conn.rollback();
            assertNull(sql.queryForObject("select tenant()",UUID.class));
            assertEquals(0,sql.queryForObject("select count(*) from batch",Integer.class));
        }
        assertEquals(1,count("select reserved from batch where id=?",lot));
        expect(200,api(buy,path+"/cancel","release",""));
        assertEquals(0,count("select reserved from batch where id=?",lot));
    }

    @Test void replayRevokesFamily() throws Exception {
        var login=login("one");
        String first=cookie(login,"refresh");
        assertTrue(login.headers().allValues("Set-Cookie").stream().anyMatch(c->c.contains("HttpOnly")&&c.startsWith("refresh=")));
        expect(403,send(request("/auth/refresh").header("Cookie",first).POST(HttpRequest.BodyPublishers.noBody())));
        var second=auth("refresh","",first);
        String jwt=token(second);
        expect(200,api(jwt,"/me",null,null));
        expect(401,auth("refresh","",first));
        expect(401,auth("refresh","",cookie(second,"refresh")));
        expect(401,api(jwt,"/me",null,null));
    }

    @Test void expiration() throws Exception {
        UUID sku=product(),lot=lot(sku,5,"ACTIVE",1);
        UUID order=UUID.fromString(field(expect(200,api(buy,"/orders","hold",body(sku,1))),"id"));
        admin.update("update purchase_order set deadline=now()-interval '1 second' where id=?",order);
        expect(409,api(sell,"/orders/"+order+"/ship","overdue",""));
        admin.queryForObject("select expire_one()",Boolean.class);
        assertEquals("EXPIRED",admin.queryForObject("select state from purchase_order where id=?",String.class,order));
        assertEquals(0,count("select reserved from batch where id=?",lot));
    }

    @Test void receiptRecallAndValidation() throws Exception {
        UUID sku=product();
        String receipt=json.writeValueAsString(Map.of("productId",sku,"number","Demo","expiry","2099-01-01","units",6));
        expect(403,api(buy,"/batches",null,receipt));
        String lot=field(expect(200,api(sell,"/batches",null,receipt)),"id");
        var invalid=api(buy,"/orders","invalid",body(sku,0));
        expect(400,invalid);
        assertTrue(invalid.headers().firstValue("Content-Type").orElseThrow().contains("application/problem+json"));
        expect(400,api(buy,"/orders","decimal",body(sku,1).replace("\"units\":1","\"units\":1.2")));
        expect(400,api(buy,"/orders",null,body(sku,1)));
        String order=field(expect(200,api(buy,"/orders","valid",body(sku,1))),"id");
        expect(200,api(sell,"/batches/"+lot+"/RECALLED",null,""));
        expect(409,api(sell,"/batches/"+lot+"/ACTIVE",null,""));
        expect(409,api(sell,"/orders/"+order+"/ship","unsafe",""));
        expect(200,api(sell,"/orders/"+order+"/reject","decline",""));
    }

    @Test void lateFailureRollsBackEveryWrite() throws Exception {
        UUID sku=product(),lot=lot(sku,5,"ACTIVE",2);
        long before=count("select count(*) from purchase_order");
        long audits=count("select count(*) from audit_log");
        long events=count("select count(*) from outbox");
        admin.execute("""
            create function fail_after_reservation() returns trigger language plpgsql as $$
            begin raise exception 'injected late failure'; end $$;
            create trigger fail_result before update on request_key
              for each row when (new.key='inject') execute function fail_after_reservation()
            """);
        try {
            expect(500,api(buy,"/orders","inject",body(sku,2)));
            assertEquals(before,count("select count(*) from purchase_order"));
            assertEquals(audits,count("select count(*) from audit_log"));
            assertEquals(events,count("select count(*) from outbox"));
            assertEquals(0,count("select count(*) from order_line where product_id=?",sku));
            assertEquals(0,count("select count(*) from allocation where batch_id=?",lot));
            assertEquals(0,count("select count(*) from request_key where key='inject'"));
            assertEquals(1,count("select count(*) from ledger where batch_id=?",lot));
            assertEquals(0,count("select reserved from batch where id=?",lot));
        } finally {
            admin.execute("drop trigger fail_result on request_key; drop function fail_after_reservation()");
        }
        expect(200,api(buy,"/orders","inject",body(sku,2)));
    }

    @Test void expiredCapabilityCannotReadStock() throws Exception {
        String jwt=token(login("two"));
        String cap=field(new String(Base64.getUrlDecoder().decode(jwt.split("[.]")[1])),"cap");
        expect(200,api(jwt,"/batches",null,null));
        assertEquals(1,admin.update("update session_family set access_until=now() where capability=sha256(convert_to(?, 'UTF8'))",cap));
        expect(401,api(jwt,"/batches",null,null));
    }
}

package com.batchwise.messaging;

import com.rabbitmq.client.*;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="BROKER_ENABLED",havingValue="true")
public class Relay {
    public static final String QUEUE="batchwise.notifications.v1";
    public static final String DEAD=QUEUE+".dead";
    private final JdbcTemplate publisher;
    private final JdbcTemplate consumer;
    private final ConnectionFactory factory=new ConnectionFactory();
    private Connection connection;
    private Channel sender;
    private Channel listener;
    private final AtomicBoolean returned=new AtomicBoolean();

    public Relay(@Value("${DB_URL}") String db,@Value("${PUBLISHER_PASSWORD}") String pub,
                 @Value("${CONSUMER_PASSWORD}") String sub,@Value("${AMQP_URL}") String uri) throws Exception {
        publisher=new JdbcTemplate(new DriverManagerDataSource(db,"bw_publisher",pub));
        consumer=new JdbcTemplate(new DriverManagerDataSource(db,"bw_consumer",sub));
        factory.setUri(uri);
        if(uri.startsWith("amqps:")) factory.enableHostnameVerification();
        factory.setAutomaticRecoveryEnabled(false);
        factory.setConnectionTimeout(5000);
    }

    private volatile long deadLetters;

    @org.springframework.beans.factory.annotation.Autowired
    void metrics(io.micrometer.core.instrument.MeterRegistry registry) {
        registry.gauge("batchwise.dead.letters",this,r -> r.deadLetters);
        registry.gauge("batchwise.outbox.lag.seconds",publisher,
            db -> db.queryForObject("select lag_seconds()",Long.class));
    }

    private void connect() throws Exception {
        if(connection!=null && connection.isOpen() && sender.isOpen() && listener.isOpen()) return;
        close();
        connection=factory.newConnection("batchwise");
        sender=connection.createChannel();
        sender.queueDeclare(DEAD,true,false,false,null);
        sender.queueDeclare(QUEUE,true,false,false,null);
        sender.confirmSelect();
        sender.addReturnListener(message -> returned.set(true));
        listener=connection.createChannel();
        listener.basicQos(1);
        listener.confirmSelect();
        Channel channel=listener;
        AtomicBoolean deadReturned=new AtomicBoolean();
        channel.addReturnListener(message -> deadReturned.set(true));
        channel.basicConsume(QUEUE,false,(tag,delivery)->consume(channel,delivery,deadReturned),tag->channel.abort());
    }

    @Scheduled(fixedDelay=60000)
    public synchronized void tick() {
        try {
            connect();
            deadLetters=sender.messageCount(DEAD);
            if(deadLetters+sender.messageCount(QUEUE)>=900) return;
            for(var row:publisher.queryForList("select * from claim_events()")) {
                UUID id=(UUID)row.get("event_id");
                String envelope=row.get("event_version")+":"+id;
                returned.set(false);
                sender.basicPublish("",QUEUE,true,MessageProperties.PERSISTENT_TEXT_PLAIN,
                    envelope.getBytes(StandardCharsets.UTF_8));
                sender.waitForConfirmsOrDie(5000);
                if(returned.get()) throw new IOException("Unroutable notification");
                publisher.queryForObject("select confirmed(?)",Object.class,id);
            }
        } catch(Exception failure) {
            LoggerFactory.getLogger(Relay.class).warn("Relay paused until next minute ({})",failure.getClass().getSimpleName());
            close();
        }
    }

    private void consume(Channel channel,Delivery delivery,AtomicBoolean deadReturned) throws IOException {
        long tag=delivery.getEnvelope().getDeliveryTag();
        for(int attempt=1;attempt<=3;attempt++) {
            try {
                String[] fields=new String(delivery.getBody(),StandardCharsets.UTF_8).split(":",2);
                consumer.queryForObject("select deliver(?,?)",Object.class,UUID.fromString(fields[1]),Integer.parseInt(fields[0]));
                channel.basicAck(tag,false);
                return;
            } catch(RuntimeException failure) {
                LoggerFactory.getLogger(Relay.class).warn("Notification attempt {} failed ({})",attempt,failure.getClass().getSimpleName());
            }
        }
        try {
            deadReturned.set(false);
            channel.basicPublish("",DEAD,true,MessageProperties.PERSISTENT_TEXT_PLAIN,delivery.getBody());
            channel.waitForConfirmsOrDie(5000);
            if(deadReturned.get()) throw new IOException("Dead letter queue unavailable");
            channel.basicAck(tag,false);
        } catch(Exception failure) {
            channel.abort();
        }
    }

    @PreDestroy
    public synchronized void close() {
        if(connection!=null) connection.abort();
        connection=null;
    }
}

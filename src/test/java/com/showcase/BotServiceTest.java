package com.showcase;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BotServiceTest {
  @Test void pausedAndReadOnlyBotsDoNotProcessPrices() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    when(db.queryForList("SELECT * FROM robot_account WHERE id=? FOR UPDATE",1L)).thenReturn(List.of(Map.of("can_write",false)));
    when(db.queryForList("SELECT * FROM trading_bot WHERE robot_id=? AND enabled=true",1L)).thenReturn(List.of(Map.of("enabled",true)));
    new BotService(db).tick(1L);
    verify(db,never()).update(anyString(),any(Object[].class));
  }
  @Test void profitableExitCreditsTheOneEuroStakeAndAdvancesCursor() {
    JdbcTemplate db = mock(JdbcTemplate.class);
    var time=Timestamp.from(Instant.now());
    when(db.queryForList("SELECT * FROM robot_account WHERE id=? FOR UPDATE",1L)).thenReturn(List.of(Map.of("can_write",true)));
    when(db.queryForList("SELECT * FROM trading_bot WHERE robot_id=? AND enabled=true",1L)).thenReturn(List.of(Map.of("symbol","AAPL","increase_minutes",5,"minimum_samples",3,"minimum_gain",new BigDecimal("5"),"trailing_decrease",BigDecimal.ONE,"last_observed_at",Timestamp.from(Instant.EPOCH),"last_price_id",0L)));
    when(db.queryForList(startsWith("SELECT id,price,observed_at"),eq("AAPL"),eq(Timestamp.from(Instant.EPOCH)),eq(0L))).thenReturn(List.of(Map.of("id",10L,"price",new BigDecimal("108"),"observed_at",time)));
    when(db.queryForList("SELECT * FROM bot_purchase WHERE robot_id=? AND sale_price IS NULL",1L)).thenReturn(List.of(Map.of("id",2L,"peak_price",new BigDecimal("110"),"purchase_price",new BigDecimal("100"),"minimum_gain",new BigDecimal("5"),"trailing_decrease",BigDecimal.ONE)));
    new BotService(db).tick(1L);
    verify(db).update("UPDATE robot_account SET balance=balance+? WHERE id=?",new BigDecimal("1.080000000000"),1L);
    verify(db).update("UPDATE trading_bot SET last_price_id=?,last_observed_at=? WHERE robot_id=?",10L,time,1L);
  }
}

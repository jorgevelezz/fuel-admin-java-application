package com.fuel.admin;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.jdbc.Sql;

import io.zonky.test.db.AutoConfigureEmbeddedDatabase;
import io.zonky.test.db.AutoConfigureEmbeddedDatabase.DatabaseProvider;

/** Tests contra un Postgres 16 real embebido (sin Docker), con el esquema de fuel_api y fuel_llm recreado cada vez. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = { "fuel.admin.token-hours=87600", "fuel.admin.cache-seconds=0" }) // el reloj de los tests está fijo; el decodificador usa el real: token largo para que no caduque
@AutoConfigureMockMvc
@AutoConfigureEmbeddedDatabase(provider = DatabaseProvider.ZONKY)
@Sql("/schema-test.sql")
@Import(TestClockConfig.class)
public @interface IntegrationTest {
}

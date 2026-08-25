package com.devflow;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The application starts.
 *
 * <p>Five lines of assertions and by far the most valuable test in the project, because
 * of everything that has to be true before they run. Loading the context wires every
 * service, binds every {@code @ConfigurationProperties} class, resolves every
 * {@code @Value} placeholder, builds the Hibernate mapping for all thirteen entities
 * against a real H2 schema, and parses every hand-written JPQL query in the thirteen
 * repositories. A typo in any one of those is a failure at startup, not at compile time -
 * which is to say a failure the compiler cannot find and this test can.
 *
 * <p>The two assertions on top of "it started" are about the demo seeder, and they are
 * here because the seeder is the one bean whose job is to write rows. The test profile
 * turns it off; if that ever stops working, every other test in the suite starts finding
 * six repositories and forty pull requests it did not create, and the failures land
 * somewhere else entirely.
 */
@SpringBootTest
class DevFlowApplicationTests {

    @Autowired
    private ApplicationContext context;

    @Test
    void contextLoads() {
        assertTrue(context.containsBean("devFlowApplication"), "the application bean should exist");
    }

    @Test
    void demoSeederIsNotInstalledUnderTest() {
        assertFalse(context.containsBeanDefinition("demoDataSeeder"),
                "devflow.demo.enabled is false in the test profile, so the seeder must not be registered");
    }
}

package com.trevorism

import com.trevorism.controller.BountyController
import io.micronaut.context.ApplicationContext
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertTrue

class BeanWiringTest {

    @Test
    void theBountyControllerAndEverythingUnderItResolve() {
        ApplicationContext context = ApplicationContext.run()
        try {
            assertTrue(context.getBean(BountyController) != null)
        } finally {
            context.close()
        }
    }
}

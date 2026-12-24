package com.dayo.careround.patientservice.audit;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/** A new endpoint fails here until somebody decides how it is audited, and names it in the right list. */
class EveryEndpointIsAuditedTest {

    // Opens the patient (or ward) through PatientAccess and records what it reads or changes.
    private static final Set<String> AUDITED = Set.of(
            "PatientController.create",
            "PatientController.getByPublicId",
            "PatientController.list",
            "PatientController.discharge",
            "PatientController.updateStatus",
            "NextOfKinController.add",
            "NextOfKinController.list",
            "NextOfKinController.requestVerification",
            "NextOfKinController.confirmVerification",
            "NextOfKinController.revoke",
            "NextOfKinController.remove");

    // Nothing about a patient, with the reason.
    private static final Set<String> EXEMPT = Set.of(
            "AuditController.list",
            "AuditController.verify");

    @Test
    void everyEndpointIsInOneOfTheLists() throws Exception {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        Set<String> found = new TreeSet<>();
        for (var bean : scanner.findCandidateComponents("com.dayo.careround.patientservice")) {
            Class<?> controller = Class.forName(bean.getBeanClassName());
            if (controller.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes")) continue; // a stand-in of another test
            for (Method method : controller.getDeclaredMethods()) {
                if (AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)) found.add(controller.getSimpleName() + "." + method.getName());
            }
        }
        Set<String> listed = new TreeSet<>(AUDITED);
        listed.addAll(EXEMPT);
        assertThat(found).isEqualTo(listed);
    }
}

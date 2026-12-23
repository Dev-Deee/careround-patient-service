package com.dayo.careround.patientservice.data.repositories;

import com.dayo.careround.patientservice.data.models.NextOfKin;
import com.dayo.careround.patientservice.data.models.OutboxEvent;
import com.dayo.careround.patientservice.data.models.Patient;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;

import static org.assertj.core.api.Assertions.assertThatCode;

// Building the repositories validates every @Query and derived query against the entities. No database is contacted.
class RepositoryQueriesTest {

    @Test
    void patientAndOutboxQueriesAreValid() {
        Configuration cfg = new Configuration().addAnnotatedClass(Patient.class).addAnnotatedClass(NextOfKin.class)
                .addAnnotatedClass(OutboxEvent.class)
                .addAnnotatedClass(com.dayo.careround.patientservice.data.models.ConsentRecord.class)
                .setProperty("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .setProperty("hibernate.boot.allow_jdbc_metadata_access", "false");
        try (SessionFactory sf = cfg.buildSessionFactory(); var em = sf.createEntityManager()) {
            JpaRepositoryFactory factory = new JpaRepositoryFactory(em);
            assertThatCode(() -> factory.getRepository(PatientRepository.class)).doesNotThrowAnyException();
            assertThatCode(() -> factory.getRepository(OutboxEventRepository.class)).doesNotThrowAnyException();
            assertThatCode(() -> factory.getRepository(NextOfKinRepository.class)).doesNotThrowAnyException();
            assertThatCode(() -> factory.getRepository(ConsentRecordRepository.class)).doesNotThrowAnyException();
        }
    }

    @Test
    void aContactIsLockedBeforeItsCodeOrConsentChanges() throws Exception {
        org.springframework.data.jpa.repository.Lock lock = NextOfKinRepository.class
                .getMethod("findForUpdate", java.util.UUID.class, java.util.UUID.class).getAnnotation(org.springframework.data.jpa.repository.Lock.class);
        org.assertj.core.api.Assertions.assertThat(lock.value()).isEqualTo(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    }
}

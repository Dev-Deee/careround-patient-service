package com.dayo.careround.patientservice.services;

import com.dayo.careround.patientservice.data.models.NextOfKin;
import com.dayo.careround.patientservice.data.models.Patient;
import com.dayo.careround.patientservice.data.models.enums.NextOfKinRelationship;
import com.dayo.careround.patientservice.data.repositories.NextOfKinRepository;
import com.dayo.careround.patientservice.data.repositories.PatientRepository;
import com.dayo.careround.patientservice.dto.request.AddNextOfKinRequest;
import jakarta.validation.Validation;
import org.hibernate.annotations.DynamicUpdate;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class NextOfKinServiceTest {

    private static AddNextOfKinRequest request(String email, Boolean consent) {
        return new AddNextOfKinRequest("A", "B", "0803 123 4567", email, NextOfKinRelationship.CHILD, null, consent);
    }

    @Test
    void thePhoneIsNormalisedAndConsentIsRecordedWithWhoAndWhen() {
        PatientRepository patients = mock(PatientRepository.class);
        Patient patient = new Patient();
        UUID staff = UUID.randomUUID();
        when(patients.findByPublicId(patient.getPublicId())).thenReturn(Optional.of(patient));
        NextOfKinRepository kins = mock(NextOfKinRepository.class);
        NextOfKinService service = new NextOfKinService(kins, patients);

        var added = service.add(patient.getPublicId(), request("", true), staff);
        assertThat(added.phone()).isEqualTo("+2348031234567");
        assertThat(added.email()).isNull();
        assertThat(added.consentGiven()).isTrue();
        assertThat(added.consentAt()).isNotNull();
        assertThat(added.phoneVerified()).isFalse();
        verify(kins).save(argThat(k -> staff.equals(k.getConsentRecordedBy())));

        var unasked = service.add(patient.getPublicId(), request(null, null), staff);
        assertThat(unasked.consentGiven()).isFalse();
        assertThat(unasked.consentAt()).isNull();
    }

    @Test
    void emailsAreChecked() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            for (String ok : new String[]{"", "ada@host.test", "a.b+c@mail.host.test"}) assertThat(factory.getValidator().validate(request(ok, null))).as(ok).isEmpty();
            for (String bad : new String[]{"ada", "ada@host", "a b@host.test", "ada@host."}) assertThat(factory.getValidator().validate(request(bad, null))).as(bad).isNotEmpty();
        }
    }

    // Moving a contact up the priority list writes the whole row otherwise, undoing a consent withdrawn meanwhile.
    @Test
    void onlyChangedColumnsAreWritten() {
        assertThat(NextOfKin.class.isAnnotationPresent(DynamicUpdate.class)).isTrue();
    }
}

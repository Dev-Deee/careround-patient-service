package com.dayo.careround.patientservice.data.models.enums;

public enum OutboxStatus {
    PENDING,
    SENT,
    DELIVERED,
    FAILED,
    DEAD_LETTER
}
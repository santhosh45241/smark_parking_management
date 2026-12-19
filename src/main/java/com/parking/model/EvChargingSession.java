package com.parking.model;

import com.parking.model.DomainEnums.ChargingStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Represents a software-simulated Electric Vehicle charging session.
 */
public class EvChargingSession {

    private long sessionId;
    private long vehicleId;
    private long slotId;
    private LocalDateTime chargingStart;
    private LocalDateTime chargingEnd;
    private ChargingStatus chargingStatus = ChargingStatus.CHARGING;
    private BigDecimal energyKwh = BigDecimal.ZERO;
    private BigDecimal chargingFee = BigDecimal.ZERO;

    private String vehicleNumber;
    private String ownerName;
    private String slotNumber;

    public long getSessionId() {
        return sessionId;
    }

    public void setSessionId(long sessionId) {
        this.sessionId = sessionId;
    }

    public long getVehicleId() {
        return vehicleId;
    }

    public void setVehicleId(long vehicleId) {
        this.vehicleId = vehicleId;
    }

    public long getSlotId() {
        return slotId;
    }

    public void setSlotId(long slotId) {
        this.slotId = slotId;
    }

    public LocalDateTime getChargingStart() {
        return chargingStart;
    }

    public void setChargingStart(LocalDateTime chargingStart) {
        this.chargingStart = chargingStart;
    }

    public LocalDateTime getChargingEnd() {
        return chargingEnd;
    }

    public void setChargingEnd(LocalDateTime chargingEnd) {
        this.chargingEnd = chargingEnd;
    }

    public ChargingStatus getChargingStatus() {
        return chargingStatus;
    }

    public void setChargingStatus(ChargingStatus chargingStatus) {
        this.chargingStatus = chargingStatus;
    }

    public BigDecimal getEnergyKwh() {
        return energyKwh;
    }

    public void setEnergyKwh(BigDecimal energyKwh) {
        this.energyKwh = energyKwh;
    }

    public BigDecimal getChargingFee() {
        return chargingFee;
    }

    public void setChargingFee(BigDecimal chargingFee) {
        this.chargingFee = chargingFee;
    }

    public String getVehicleNumber() {
        return vehicleNumber;
    }

    public void setVehicleNumber(String vehicleNumber) {
        this.vehicleNumber = vehicleNumber;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public void setOwnerName(String ownerName) {
        this.ownerName = ownerName;
    }

    public String getSlotNumber() {
        return slotNumber;
    }

    public void setSlotNumber(String slotNumber) {
        this.slotNumber = slotNumber;
    }
}

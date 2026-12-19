package com.parking.model;

import com.parking.model.DomainEnums.PaymentMethod;
import com.parking.model.DomainEnums.PaymentStatus;
import com.parking.model.DomainEnums.RecordStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Represents a parking entry/exit lifecycle record.
 */
public class ParkingRecord {

    private long recordId;
    private long vehicleId;
    private long slotId;
    private String ticketId;
    private LocalDateTime entryTime;
    private LocalDateTime exitTime;
    private long parkingDurationMinutes;
    private int rateBlockMinutes = 60;
    private BigDecimal appliedFirstRate;
    private BigDecimal appliedAdditionalRate;
    private BigDecimal parkingFee = BigDecimal.ZERO;
    private RecordStatus recordStatus = RecordStatus.ACTIVE;
    private boolean lostTicket;
    private BigDecimal lostTicketFee = BigDecimal.ZERO;
    private String replacementTicketId;

    // Joined display fields
    private String vehicleNumber;
    private VehicleType vehicleType;
    private String ownerName;
    private String contactNumber;
    private String slotNumber;
    private DomainEnums.SlotType slotType;
    private String receiptNumber;
    private PaymentMethod paymentMethod;
    private PaymentStatus paymentStatus;

    public long getRecordId() {
        return recordId;
    }

    public void setRecordId(long recordId) {
        this.recordId = recordId;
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

    public String getTicketId() {
        return ticketId;
    }

    public void setTicketId(String ticketId) {
        this.ticketId = ticketId;
    }

    public LocalDateTime getEntryTime() {
        return entryTime;
    }

    public void setEntryTime(LocalDateTime entryTime) {
        this.entryTime = entryTime;
    }

    public LocalDateTime getExitTime() {
        return exitTime;
    }

    public void setExitTime(LocalDateTime exitTime) {
        this.exitTime = exitTime;
    }

    public long getParkingDurationMinutes() {
        return parkingDurationMinutes;
    }

    public void setParkingDurationMinutes(long parkingDurationMinutes) {
        this.parkingDurationMinutes = parkingDurationMinutes;
    }

    public int getRateBlockMinutes() {
        return rateBlockMinutes;
    }

    public void setRateBlockMinutes(int rateBlockMinutes) {
        this.rateBlockMinutes = rateBlockMinutes > 0 ? rateBlockMinutes : 60;
    }

    public BigDecimal getAppliedFirstRate() {
        return appliedFirstRate;
    }

    public void setAppliedFirstRate(BigDecimal appliedFirstRate) {
        this.appliedFirstRate = appliedFirstRate;
    }

    public BigDecimal getAppliedAdditionalRate() {
        return appliedAdditionalRate;
    }

    public void setAppliedAdditionalRate(BigDecimal appliedAdditionalRate) {
        this.appliedAdditionalRate = appliedAdditionalRate;
    }

    public BigDecimal getParkingFee() {
        return parkingFee;
    }

    public void setParkingFee(BigDecimal parkingFee) {
        this.parkingFee = parkingFee;
    }

    public RecordStatus getRecordStatus() {
        return recordStatus;
    }

    public void setRecordStatus(RecordStatus recordStatus) {
        this.recordStatus = recordStatus;
    }

    public boolean isLostTicket() {
        return lostTicket;
    }

    public void setLostTicket(boolean lostTicket) {
        this.lostTicket = lostTicket;
    }

    public BigDecimal getLostTicketFee() {
        return lostTicketFee;
    }

    public void setLostTicketFee(BigDecimal lostTicketFee) {
        this.lostTicketFee = lostTicketFee;
    }

    public String getReplacementTicketId() {
        return replacementTicketId;
    }

    public void setReplacementTicketId(String replacementTicketId) {
        this.replacementTicketId = replacementTicketId;
    }

    public String getVehicleNumber() {
        return vehicleNumber;
    }

    public void setVehicleNumber(String vehicleNumber) {
        this.vehicleNumber = vehicleNumber;
    }

    public VehicleType getVehicleType() {
        return vehicleType;
    }

    public void setVehicleType(VehicleType vehicleType) {
        this.vehicleType = vehicleType;
    }

    public String getOwnerName() {
        return ownerName;
    }

    public void setOwnerName(String ownerName) {
        this.ownerName = ownerName;
    }

    public String getContactNumber() {
        return contactNumber;
    }

    public void setContactNumber(String contactNumber) {
        this.contactNumber = contactNumber;
    }

    public String getSlotNumber() {
        return slotNumber;
    }

    public void setSlotNumber(String slotNumber) {
        this.slotNumber = slotNumber;
    }

    public DomainEnums.SlotType getSlotType() {
        return slotType;
    }

    public void setSlotType(DomainEnums.SlotType slotType) {
        this.slotType = slotType;
    }

    public String getReceiptNumber() {
        return receiptNumber;
    }

    public void setReceiptNumber(String receiptNumber) {
        this.receiptNumber = receiptNumber;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public void setPaymentMethod(PaymentMethod paymentMethod) {
        this.paymentMethod = paymentMethod;
    }

    public PaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public void setPaymentStatus(PaymentStatus paymentStatus) {
        this.paymentStatus = paymentStatus;
    }
}

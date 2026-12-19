package com.parking.model;

import com.parking.model.DomainEnums.SlotStatus;
import com.parking.model.DomainEnums.SlotType;

/**
 * Represents a physical parking slot in the Smart Parking Lot.
 */
public class ParkingSlot {

    private long slotId;
    private String slotNumber;
    private SlotType slotType;
    private SlotStatus slotStatus;
    private boolean evSlot;
    private boolean vipSlot;

    // Transient enriched fields for UI display
    private String activeVehicleNumber;
    private String activeOwnerName;
    private String activeTicketId;
    private String reservationSummary;

    public ParkingSlot() {
    }

    public ParkingSlot(String slotNumber, SlotType slotType, SlotStatus slotStatus, boolean evSlot, boolean vipSlot) {
        this.slotNumber = slotNumber;
        this.slotType = slotType;
        this.slotStatus = slotStatus;
        this.evSlot = evSlot;
        this.vipSlot = vipSlot;
    }

    public long getSlotId() {
        return slotId;
    }

    public void setSlotId(long slotId) {
        this.slotId = slotId;
    }

    public String getSlotNumber() {
        return slotNumber;
    }

    public void setSlotNumber(String slotNumber) {
        this.slotNumber = slotNumber;
    }

    public SlotType getSlotType() {
        return slotType;
    }

    public void setSlotType(SlotType slotType) {
        this.slotType = slotType;
    }

    public SlotStatus getSlotStatus() {
        return slotStatus;
    }

    public void setSlotStatus(SlotStatus slotStatus) {
        this.slotStatus = slotStatus;
    }

    public boolean isEvSlot() {
        return evSlot;
    }

    public void setEvSlot(boolean evSlot) {
        this.evSlot = evSlot;
    }

    public boolean isVipSlot() {
        return vipSlot;
    }

    public void setVipSlot(boolean vipSlot) {
        this.vipSlot = vipSlot;
    }

    public String getActiveVehicleNumber() {
        return activeVehicleNumber;
    }

    public void setActiveVehicleNumber(String activeVehicleNumber) {
        this.activeVehicleNumber = activeVehicleNumber;
    }

    public String getActiveOwnerName() {
        return activeOwnerName;
    }

    public void setActiveOwnerName(String activeOwnerName) {
        this.activeOwnerName = activeOwnerName;
    }

    public String getActiveTicketId() {
        return activeTicketId;
    }

    public void setActiveTicketId(String activeTicketId) {
        this.activeTicketId = activeTicketId;
    }

    public String getReservationSummary() {
        return reservationSummary;
    }

    public void setReservationSummary(String reservationSummary) {
        this.reservationSummary = reservationSummary;
    }
}

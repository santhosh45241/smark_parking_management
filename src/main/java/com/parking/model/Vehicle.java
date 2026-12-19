package com.parking.model;

import com.parking.model.DomainEnums.SlotType;
import com.parking.util.ValidationUtil;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Abstract base class representing any vehicle managed by the Smart Parking Lot System.
 * Demonstrates Abstraction, Encapsulation, Inheritance, and Polymorphism.
 */
public abstract class Vehicle {

    private long vehicleId;
    private String vehicleNumber;
    private String ownerName;
    private String contactNumber;
    private LocalDateTime createdAt;

    protected Vehicle() {
        this.createdAt = LocalDateTime.now();
    }

    protected Vehicle(String vehicleNumber, String ownerName, String contactNumber) {
        setVehicleNumber(vehicleNumber);
        setOwnerName(ownerName);
        setContactNumber(contactNumber);
        this.createdAt = LocalDateTime.now();
    }

    public abstract VehicleType getVehicleType();

    public abstract SlotType getPreferredSlotType();

    public abstract List<SlotType> getCompatibleSlotTypes();

    public abstract boolean requiresChargingPoint();

    public abstract String getParkingGuideline();

    public long getVehicleId() {
        return vehicleId;
    }

    public void setVehicleId(long vehicleId) {
        this.vehicleId = vehicleId;
    }

    public String getVehicleNumber() {
        return vehicleNumber;
    }

    public void setVehicleNumber(String vehicleNumber) {
        this.vehicleNumber = ValidationUtil.normalizeVehicleNumber(vehicleNumber);
    }

    public String getOwnerName() {
        return ownerName;
    }

    public void setOwnerName(String ownerName) {
        this.ownerName = ownerName == null ? "" : ownerName.trim();
    }

    public String getContactNumber() {
        return contactNumber;
    }

    public void setContactNumber(String contactNumber) {
        this.contactNumber = ValidationUtil.normalizeContactNumber(contactNumber);
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public String getSummaryLabel() {
        return vehicleNumber + " (" + getVehicleType().getDisplayName() + ")";
    }

    /**
     * Factory method creating the appropriate concrete Vehicle subclass.
     */
    public static Vehicle create(VehicleType type, String vehicleNumber, String ownerName, String contactNumber) {
        if (type == null) {
            throw new IllegalArgumentException("Vehicle type is required.");
        }
        return switch (type) {
            case TWO_WHEELER -> new TwoWheeler(vehicleNumber, ownerName, contactNumber);
            case CAR -> new Car(vehicleNumber, ownerName, contactNumber);
            case BUS -> new Bus(vehicleNumber, ownerName, contactNumber);
            case OTHER -> new OtherVehicle(vehicleNumber, ownerName, contactNumber);
            case ELECTRIC_VEHICLE -> new ElectricVehicle(vehicleNumber, ownerName, contactNumber);
        };
    }
}

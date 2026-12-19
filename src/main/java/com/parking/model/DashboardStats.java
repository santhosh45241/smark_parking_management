package com.parking.model;

import java.math.BigDecimal;

/**
 * Aggregated real-time statistics retrieved from MySQL for the Dashboard.
 */
public class DashboardStats {

    private int totalSlots;
    private int availableSlots;
    private int occupiedSlots;
    private int reservedSlots;
    private int disabledSlots;
    private int totalVehiclesParked;
    private int todayEntries;
    private int todayExits;
    private BigDecimal todayRevenue = BigDecimal.ZERO;
    private BigDecimal monthlyRevenue = BigDecimal.ZERO;
    private double occupancyPercentage;

    public int getTotalSlots() {
        return totalSlots;
    }

    public void setTotalSlots(int totalSlots) {
        this.totalSlots = totalSlots;
    }

    public int getAvailableSlots() {
        return availableSlots;
    }

    public void setAvailableSlots(int availableSlots) {
        this.availableSlots = availableSlots;
    }

    public int getOccupiedSlots() {
        return occupiedSlots;
    }

    public void setOccupiedSlots(int occupiedSlots) {
        this.occupiedSlots = occupiedSlots;
    }

    public int getReservedSlots() {
        return reservedSlots;
    }

    public void setReservedSlots(int reservedSlots) {
        this.reservedSlots = reservedSlots;
    }

    public int getDisabledSlots() {
        return disabledSlots;
    }

    public void setDisabledSlots(int disabledSlots) {
        this.disabledSlots = disabledSlots;
    }

    public int getTotalVehiclesParked() {
        return totalVehiclesParked;
    }

    public void setTotalVehiclesParked(int totalVehiclesParked) {
        this.totalVehiclesParked = totalVehiclesParked;
    }

    public int getTodayEntries() {
        return todayEntries;
    }

    public void setTodayEntries(int todayEntries) {
        this.todayEntries = todayEntries;
    }

    public int getTodayExits() {
        return todayExits;
    }

    public void setTodayExits(int todayExits) {
        this.todayExits = todayExits;
    }

    public BigDecimal getTodayRevenue() {
        return todayRevenue;
    }

    public void setTodayRevenue(BigDecimal todayRevenue) {
        this.todayRevenue = todayRevenue;
    }

    public BigDecimal getMonthlyRevenue() {
        return monthlyRevenue;
    }

    public void setMonthlyRevenue(BigDecimal monthlyRevenue) {
        this.monthlyRevenue = monthlyRevenue;
    }

    public double getOccupancyPercentage() {
        return occupancyPercentage;
    }

    public void setOccupancyPercentage(double occupancyPercentage) {
        this.occupancyPercentage = occupancyPercentage;
    }
}

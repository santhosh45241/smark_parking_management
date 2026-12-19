package com.parking;

import com.parking.model.DomainEnums.SlotType;
import com.parking.model.Vehicle;
import com.parking.model.VehicleType;
import com.parking.service.ParkingFeeCalculator;
import com.parking.util.PasswordUtil;
import com.parking.util.ValidationUtil;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class ParkingFeeCalculatorTest {

    private final ParkingFeeCalculator calculator = new ParkingFeeCalculator();

    @Test
    void testCarPromptExample2Hours20Minutes() {
        BigDecimal fee = calculator.calculateFee(140, new BigDecimal("30.00"), new BigDecimal("20.00"));
        assertEquals(new BigDecimal("70.00"), fee);
    }

    @Test
    void testMinimumFirstHourCharge() {
        assertEquals(new BigDecimal("10.00"),
                calculator.calculateFee(0, new BigDecimal("10.00"), new BigDecimal("5.00")));
        assertEquals(new BigDecimal("10.00"),
                calculator.calculateFee(45, new BigDecimal("10.00"), new BigDecimal("5.00")));
        assertEquals(new BigDecimal("10.00"),
                calculator.calculateFee(60, new BigDecimal("10.00"), new BigDecimal("5.00")));
        assertEquals(new BigDecimal("15.00"),
                calculator.calculateFee(61, new BigDecimal("10.00"), new BigDecimal("5.00")));
    }

    @Test
    void testCustomTimeBlockAndEditableTariff() {
        // 30-min block: ₹50 for first 30 mins, ₹25 per extra 30 mins; 70 mins = 1st block (50) + 2 extra blocks (50) = 100.00
        assertEquals(new BigDecimal("100.00"),
                calculator.calculateFee(70, 30, new BigDecimal("50.00"), new BigDecimal("25.00")));
        assertEquals(new BigDecimal("50.00"),
                calculator.calculateFee(25, 30, new BigDecimal("50.00"), new BigDecimal("25.00")));
    }

    @Test
    void testNegativeDurationRejected() {
        LocalDateTime entry = LocalDateTime.of(2026, 12, 19, 12, 0);
        LocalDateTime exit = LocalDateTime.of(2026, 12, 19, 11, 30);
        assertThrows(IllegalArgumentException.class, () -> calculator.calculateDurationMinutes(entry, exit));
        assertThrows(IllegalArgumentException.class, () ->
                calculator.calculateFee(-5, new BigDecimal("30.00"), new BigDecimal("20.00")));
    }

    @Test
    void testEvChargingCalculations() {
        assertEquals(new BigDecimal("7.20"), calculator.calculateSimulatedEnergyKwh(60));
        assertEquals(new BigDecimal("80.00"),
                calculator.calculateEvChargingFee(65, new BigDecimal("40.00")));
    }

    @Test
    void testOopPolymorphismAndInheritance() {
        Vehicle tw = Vehicle.create(VehicleType.TWO_WHEELER, "tn 01 ab 1234", "Ravi", "9876543210");
        Vehicle ev = Vehicle.create(VehicleType.ELECTRIC_VEHICLE, "KA-01-EV-9999", "Ananya", "9876543211");
        Vehicle bus = Vehicle.create(VehicleType.BUS, "MH12BUS001", "TransCo", "9876543212");

        assertEquals("TN01AB1234", tw.getVehicleNumber());
        assertEquals(SlotType.TWO_WHEELER, tw.getPreferredSlotType());
        assertFalse(tw.requiresChargingPoint());

        assertEquals(SlotType.EV, ev.getPreferredSlotType());
        assertTrue(ev.requiresChargingPoint());

        assertEquals(SlotType.BUS, bus.getPreferredSlotType());
        assertFalse(bus.getCompatibleSlotTypes().contains(SlotType.TWO_WHEELER));
    }

    @Test
    void testValidationAndPasswordHashing() {
        assertTrue(ValidationUtil.isValidVehicleNumber("TN01AB1234"));
        assertTrue(ValidationUtil.isValidVehicleNumber("KA-05-EV-2026"));
        assertFalse(ValidationUtil.isValidVehicleNumber("12345"));
        assertFalse(ValidationUtil.isValidVehicleNumber("@@"));

        assertTrue(ValidationUtil.isValidContactNumber("9876543210"));
        assertTrue(ValidationUtil.isValidContactNumber("+91 98765 43210"));
        assertFalse(ValidationUtil.isValidContactNumber("12345"));

        String hash = PasswordUtil.hashPassword("Secret@123");
        assertNotEquals("Secret@123", hash);
        assertTrue(PasswordUtil.verifyPassword("Secret@123", hash));
        assertFalse(PasswordUtil.verifyPassword("WrongPass", hash));
    }
}

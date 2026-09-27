package org.example.vehicles_rental.service;

import lombok.RequiredArgsConstructor;
import org.example.vehicles_rental.admin.setting.service.NotificationService;
import org.example.vehicles_rental.dto.request.BookingRequest;
import org.example.vehicles_rental.dto.response.BookingResponse;
import org.example.vehicles_rental.entity.Booking;
import org.example.vehicles_rental.entity.User;
import org.example.vehicles_rental.entity.Vehicle;
import org.example.vehicles_rental.enums.BookingStatus;
import org.example.vehicles_rental.exception.BookingNotFound;
import org.example.vehicles_rental.exception.InvalidBooking;
import org.example.vehicles_rental.exception.UserNotFound;
import org.example.vehicles_rental.exception.VehicleNotFound;
import org.example.vehicles_rental.repository.BookingRepository;
import org.example.vehicles_rental.repository.PaymentRepository;
import org.example.vehicles_rental.repository.UserRepository;
import org.example.vehicles_rental.repository.VehicleRepository;
import org.springframework.stereotype.Service;
import org.example.vehicles_rental.entity.Payment;
import org.example.vehicles_rental.enums.PaymentStatus;
import org.example.vehicles_rental.repository.PaymentRepository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
@RequiredArgsConstructor
public class BookingServiceImpl implements BookingService {

    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final VehicleRepository vehicleRepository;
    private final PaymentRepository paymentRepository;
    private final NotificationService notificationService;
    private final TelegramNotificationService telegramNotificationService;

    @Override
    public BookingResponse create(BookingRequest request) {
        User user = userRepository.findById(request.getUserId())
                .orElseThrow(() -> new UserNotFound("User not found"));
        Vehicle vehicle = vehicleRepository.findById(request.getVehicleId())
                .orElseThrow(() -> new VehicleNotFound("Vehicle not found"));
       if (!request.getPickupDate().isBefore(request.getReturnDate())){
           throw new InvalidBooking("Return date must be after pickup date");
       }
        boolean alreadyBooked = bookingRepository.existsOverlappingBooking(
                request.getVehicleId(),
                request.getPickupDate(),
                request.getReturnDate(),
                List.of(
                        BookingStatus.PENDING,
                        BookingStatus.CONFIRMED,
                        BookingStatus.RENTED
                )
        );
       if (alreadyBooked){
           throw new InvalidBooking("Vehicle is already booked for these dates");
       }
        int totalDays = Math.toIntExact(ChronoUnit.DAYS.between(
                request.getPickupDate(),
                request.getReturnDate()
        ));

        BigDecimal totalPrice = vehicle.getPricePerDay()
                        .multiply(BigDecimal.valueOf(totalDays));
        Booking booking = new Booking();
        booking.setUser(user);
        booking.setVehicle(vehicle);
        booking.setPickupDate(request.getPickupDate());
        booking.setReturnDate(request.getReturnDate());
        booking.setTotalDays(totalDays);
        booking.setTotalPrice(totalPrice);
        booking.setStatus(BookingStatus.PENDING);
        Booking saved = bookingRepository.save(booking);
        try {
            telegramNotificationService.notifyNewBooking(saved);
        } catch (Exception e) {
            System.out.println("Telegram booking notification failed:");
            e.printStackTrace();
        }

        try {
            notificationService.notifyNewBooking(saved);
        } catch (Exception e) {
            System.out.println("Notification failed: " + e.getMessage());
        }

        return mapToResponse(saved);

       
    }
    @Override
    public BookingResponse getById(Long id) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new BookingNotFound(id));
        return mapToResponse(booking);
    }
    @Override
    public List<BookingResponse> getAll() {
        return bookingRepository.findAll()
                .stream()
                .map(this::mapToResponse)
                .toList();
    }
    @Override
    public BookingResponse update(Long id, BookingRequest request) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new BookingNotFound(id));
        if (request.getUserId() != null) {
            User user = userRepository.findById(request.getUserId())
                    .orElseThrow(() -> new UserNotFound("User not found"));
            booking.setUser(user);
        }
        if (request.getVehicleId() != null) {
            Vehicle vehicle = vehicleRepository.findById(request.getVehicleId())
                    .orElseThrow(() -> new VehicleNotFound("Vehicle not found"));
            booking.setVehicle(vehicle);
        }
        if (request.getPickupDate() != null) {
            booking.setPickupDate(request.getPickupDate());
        }
        if (request.getReturnDate() != null) {
            booking.setReturnDate(request.getReturnDate());
        }
        if (booking.getPickupDate() == null || booking.getReturnDate() == null) {
            throw new InvalidBooking("Pickup date and return date are required");
        }
        if (!booking.getReturnDate()
                .isAfter(booking.getPickupDate())) {
            throw new InvalidBooking(
                    "Return date must be after pickup date"
            );
        }
        // Check vehicle availability
        boolean alreadyBooked =
                bookingRepository.existsOverlappingBookingForUpdate(
                        booking.getVehicle().getId(),
                        booking.getId(),
                        booking.getPickupDate(),
                        booking.getReturnDate(),
                        List.of(
                                BookingStatus.PENDING,
                                BookingStatus.CONFIRMED,
                                BookingStatus.RENTED
                        )
                );

        if (alreadyBooked) {
            throw new InvalidBooking(
                    "Vehicle is already booked for these dates"
            );
        }
        long days = ChronoUnit.DAYS.between(
                booking.getPickupDate(),
                booking.getReturnDate()
        );
        int totalDays = (int) Math.max(days, 1);
        booking.setTotalDays(totalDays);
        BigDecimal totalPrice = booking.getVehicle()
                        .getPricePerDay()
                        .multiply(BigDecimal.valueOf(totalDays));
        booking.setTotalPrice(totalPrice);
        BookingStatus oldStatus = booking.getStatus();

        if (request.getStatus() != null) {
            booking.setStatus(request.getStatus());
        }
        Booking updated = bookingRepository.save(booking);
        if (oldStatus != BookingStatus.CANCELLED
                && updated.getStatus() == BookingStatus.CANCELLED) {

            notificationService.notifyBookingCancellation(updated);
        }

        return mapToResponse(updated);
    }
    @Override
    @Transactional
    public BookingResponse cancel(Long id) {

        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new BookingNotFound(id));

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            throw new InvalidBooking("Booking is already cancelled");
        }

        booking.setStatus(BookingStatus.CANCELLED);

        Booking cancelled = bookingRepository.save(booking);

        try {
            notificationService.notifyBookingCancellation(cancelled);
        } catch (Exception e) {
            System.out.println("Notification failed: " + e.getMessage());
        }

        try {
            telegramNotificationService.notifyBookingCancelled(cancelled);
        } catch (Exception e) {
            System.out.println("Telegram cancellation notification failed:");
            e.printStackTrace();
        }

        return mapToResponse(cancelled);
    }
    @Override
    public void delete(Long id) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new BookingNotFound(id));
        bookingRepository.delete(booking);
    }

    private BookingResponse mapToResponse(Booking booking) {

        PaymentStatus paymentStatus = paymentRepository
                .findByBookingId(booking.getId())
                .map(Payment::getPaymentStatus)
                .orElse(null);

        return new BookingResponse(
                booking.getId(),
                booking.getUser().getId(),
                booking.getUser().getName(),
                booking.getVehicle().getId(),
                booking.getVehicle().getName(),
                booking.getPickupDate(),
                booking.getReturnDate(),
                booking.getTotalDays(),
                booking.getTotalPrice(),
                booking.getStatus(),
                paymentStatus
        );
    }
    @Override
    public List<BookingResponse> getMyBookings(Long userId) {

        return bookingRepository.findByUserId(userId)
                .stream()
                .map(this::mapToResponse)
                .toList();
    }

    @Override
    public List<BookingResponse> getVehicleBookings(Long vehicleId) {

        return bookingRepository.findByVehicleId(vehicleId)
                .stream()
                .filter(booking ->
                        booking.getStatus() == BookingStatus.PENDING
                                || booking.getStatus() == BookingStatus.CONFIRMED
                                || booking.getStatus() == BookingStatus.RENTED
                )
                .map(this::mapToResponse)
                .toList();
    }


}
package com.mgtravels.desktop.data

import com.mgtravels.desktop.platform.WindowsPaths
import com.mgtravels.shared.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet

/**
 * Windows Desktop SQLite JDBC persistence matching Android's 16-table schema
 * (`mg_travels_desktop.db` stored under `%APPDATA%\MG TRAVELS\db\`).
 */
class DesktopDatabase(
    private val dbFile: File = WindowsPaths.databaseFile()
) {
    private val dbLock = Any()
    private val revision = MutableStateFlow(0L)

    init {
        dbFile.parentFile?.mkdirs()
        withConnection { conn -> createSchema(conn) }
    }

    private fun <T> withConnection(block: (Connection) -> T): T = synchronized(dbLock) {
        DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { conn ->
            conn.createStatement().use { st ->
                st.execute("PRAGMA journal_mode=WAL;")
                st.execute("PRAGMA synchronous=NORMAL;")
            }
            block(conn)
        }
    }

    private fun notifyChanged() {
        revision.value = revision.value + 1L
    }

    private fun <T> observe(loader: () -> T): Flow<T> = revision.map {
        withContext(Dispatchers.IO) { loader() }
    }

    private fun createSchema(conn: Connection) {
        val ddl = listOf(
            """CREATE TABLE IF NOT EXISTS accounts (
                id TEXT PRIMARY KEY, username TEXT NOT NULL, email TEXT NOT NULL,
                displayName TEXT NOT NULL, passwordHash TEXT NOT NULL DEFAULT '',
                isActive INTEGER NOT NULL DEFAULT 1, createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL, version INTEGER NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS auth_sessions (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, deviceId TEXT NOT NULL,
                deviceName TEXT NOT NULL, platform TEXT NOT NULL, ipAddress TEXT NOT NULL DEFAULT '',
                isCurrent INTEGER NOT NULL DEFAULT 0, isRevoked INTEGER NOT NULL DEFAULT 0,
                createdAt INTEGER NOT NULL, expiresAt INTEGER NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS devices (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, deviceName TEXT NOT NULL,
                osType TEXT NOT NULL, osVersion TEXT NOT NULL DEFAULT '',
                lastActiveAt INTEGER NOT NULL, isCurrentDevice INTEGER NOT NULL DEFAULT 1,
                isTrusted INTEGER NOT NULL DEFAULT 1
            )""",
            """CREATE TABLE IF NOT EXISTS drivers (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, name TEXT NOT NULL,
                mobile TEXT NOT NULL, whatsappNumber TEXT NOT NULL, address TEXT NOT NULL DEFAULT '',
                licenceNumber TEXT NOT NULL, licenceExpiryDate TEXT NOT NULL,
                availabilityStatus TEXT NOT NULL, assignedVehicleId TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT '', isArchived INTEGER NOT NULL DEFAULT 0,
                createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL,
                version INTEGER NOT NULL, syncStatus TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS vehicles (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, name TEXT NOT NULL,
                registrationNumber TEXT NOT NULL, model TEXT NOT NULL DEFAULT '',
                vehicleType TEXT NOT NULL, seatingCapacity INTEGER NOT NULL,
                insuranceExpiryDate TEXT NOT NULL, fitnessExpiryDate TEXT NOT NULL,
                permitExpiryDate TEXT NOT NULL, availabilityStatus TEXT NOT NULL,
                defaultPerKmRate REAL NOT NULL, isArchived INTEGER NOT NULL DEFAULT 0,
                createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL,
                version INTEGER NOT NULL, syncStatus TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS bookings (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, bookingCode TEXT NOT NULL,
                bookingDate TEXT NOT NULL, journeyDate TEXT NOT NULL, pickupTime TEXT NOT NULL,
                customerName TEXT NOT NULL, customerMobile TEXT NOT NULL, customerWhatsApp TEXT NOT NULL,
                pickupAddress TEXT NOT NULL, destinationAddress TEXT NOT NULL,
                specialInstructions TEXT NOT NULL DEFAULT '',
                pickupLat REAL, pickupLng REAL, destinationLat REAL, destinationLng REAL,
                stopsJson TEXT NOT NULL DEFAULT '[]', totalKilometres REAL NOT NULL DEFAULT 0,
                tripType TEXT NOT NULL DEFAULT 'One-way',
                vehicleId TEXT NOT NULL DEFAULT '', vehicleName TEXT NOT NULL DEFAULT '', vehicleNumber TEXT NOT NULL DEFAULT '',
                driverId TEXT NOT NULL DEFAULT '', driverName TEXT NOT NULL DEFAULT '', driverPhone TEXT NOT NULL DEFAULT '',
                bookingNotes TEXT NOT NULL DEFAULT '',
                perKmRate REAL NOT NULL DEFAULT 0, baseCharges REAL NOT NULL DEFAULT 0,
                tollCharges REAL NOT NULL DEFAULT 0, driverCharges REAL NOT NULL DEFAULT 0,
                nightCharges REAL NOT NULL DEFAULT 0, parkingCharges REAL NOT NULL DEFAULT 0,
                extraCharges REAL NOT NULL DEFAULT 0, discount REAL NOT NULL DEFAULT 0,
                totalAmount REAL NOT NULL DEFAULT 0, advancePayment REAL NOT NULL DEFAULT 0,
                remainingAmount REAL NOT NULL DEFAULT 0,
                paymentStatus TEXT NOT NULL DEFAULT 'Pending', bookingStatus TEXT NOT NULL DEFAULT 'Confirmed',
                isDeleted INTEGER NOT NULL DEFAULT 0,
                createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL,
                version INTEGER NOT NULL, syncStatus TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS booking_payments (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, bookingId TEXT NOT NULL,
                bookingCode TEXT NOT NULL, amount REAL NOT NULL, paymentType TEXT NOT NULL,
                paymentDate TEXT NOT NULL, paymentTime TEXT NOT NULL, paymentMethod TEXT NOT NULL,
                notes TEXT NOT NULL DEFAULT '', createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL, version INTEGER NOT NULL, syncStatus TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS booking_status_history (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, bookingId TEXT NOT NULL,
                oldStatus TEXT NOT NULL, newStatus TEXT NOT NULL, note TEXT NOT NULL DEFAULT '',
                changedAt INTEGER NOT NULL, changedByDevice TEXT NOT NULL DEFAULT '',
                version INTEGER NOT NULL, syncStatus TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS notifications (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, title TEXT NOT NULL,
                message TEXT NOT NULL, category TEXT NOT NULL, relatedRecordId TEXT NOT NULL DEFAULT '',
                isRead INTEGER NOT NULL DEFAULT 0, createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL, version INTEGER NOT NULL, syncStatus TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS backup_history (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, fileName TEXT NOT NULL,
                remoteFileId TEXT NOT NULL DEFAULT '', storageLocation TEXT NOT NULL,
                backupType TEXT NOT NULL, sha256Checksum TEXT NOT NULL,
                sizeBytes INTEGER NOT NULL, recordCount INTEGER NOT NULL,
                status TEXT NOT NULL, errorMessage TEXT NOT NULL DEFAULT '', createdAt INTEGER NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS report_history (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, fileName TEXT NOT NULL,
                periodType TEXT NOT NULL, periodKey TEXT NOT NULL, localFilePath TEXT NOT NULL,
                remoteFileId TEXT NOT NULL DEFAULT '', storageLocation TEXT NOT NULL,
                bookingCount INTEGER NOT NULL, totalRevenue REAL NOT NULL,
                totalReceived REAL NOT NULL, totalPending REAL NOT NULL,
                uploadStatus TEXT NOT NULL, generatedAt INTEGER NOT NULL, version INTEGER NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS whatsapp_message_history (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, bookingId TEXT NOT NULL,
                recipientRole TEXT NOT NULL, recipientName TEXT NOT NULL, recipientPhone TEXT NOT NULL,
                messageType TEXT NOT NULL, messagePreview TEXT NOT NULL, status TEXT NOT NULL,
                sentAt INTEGER NOT NULL, version INTEGER NOT NULL, syncStatus TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS app_settings (
                accountId TEXT PRIMARY KEY, businessName TEXT NOT NULL,
                defaultPerKmRate REAL NOT NULL, defaultNightCharge REAL NOT NULL,
                defaultDriverAllowance REAL NOT NULL, autoLocalBackupEnabled INTEGER NOT NULL,
                autoCloudBackupEnabled INTEGER NOT NULL, reminderHoursBefore INTEGER NOT NULL,
                expiryReminderDays INTEGER NOT NULL, languageCode TEXT NOT NULL,
                updatedAt INTEGER NOT NULL, version INTEGER NOT NULL, syncStatus TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS sync_history (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, direction TEXT NOT NULL,
                status TEXT NOT NULL, uploadedCount INTEGER NOT NULL, downloadedCount INTEGER NOT NULL,
                conflictCount INTEGER NOT NULL, message TEXT NOT NULL, syncedAt INTEGER NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS pending_sync_ops (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, collectionName TEXT NOT NULL,
                recordId TEXT NOT NULL, operation TEXT NOT NULL, payloadJson TEXT NOT NULL,
                localVersion INTEGER NOT NULL, queuedAt INTEGER NOT NULL,
                retryCount INTEGER NOT NULL DEFAULT 0, lastError TEXT NOT NULL DEFAULT ''
            )""",
            """CREATE TABLE IF NOT EXISTS cloud_backup_queue (
                id TEXT PRIMARY KEY, accountId TEXT NOT NULL, periodKey TEXT NOT NULL,
                remoteFileName TEXT NOT NULL, displayFileName TEXT NOT NULL,
                localFilePath TEXT NOT NULL, sha256Checksum TEXT NOT NULL,
                bookingCount INTEGER NOT NULL, status TEXT NOT NULL,
                remoteFileId TEXT NOT NULL DEFAULT '', retryCount INTEGER NOT NULL DEFAULT 0,
                lastError TEXT NOT NULL DEFAULT '', updatedAt INTEGER NOT NULL
            )"""
        )
        conn.createStatement().use { st ->
            ddl.forEach { st.execute(it) }
        }
    }

    // ==================== ACCOUNTS, SESSIONS, DEVICES ====================

    fun findAccountByIdentifier(identifier: String): AccountRecord? = withConnection { conn ->
        val clean = identifier.trim()
        conn.prepareStatement(
            "SELECT * FROM accounts WHERE LOWER(email) = LOWER(?) OR LOWER(username) = LOWER(?) LIMIT 1"
        ).use { ps ->
            ps.setString(1, clean)
            ps.setString(2, clean)
            ps.executeQuery().use { rs ->
                if (rs.next()) readAccount(rs) else null
            }
        }
    }

    fun upsertAccount(account: AccountRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT INTO accounts (id, username, email, displayName, passwordHash, isActive, createdAt, updatedAt, version)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                   ON CONFLICT(id) DO UPDATE SET
                   username=excluded.username, email=excluded.email, displayName=excluded.displayName,
                   passwordHash=excluded.passwordHash, isActive=excluded.isActive,
                   updatedAt=excluded.updatedAt, version=excluded.version"""
            ).use { ps ->
                ps.setString(1, account.id)
                ps.setString(2, account.username)
                ps.setString(3, account.email)
                ps.setString(4, account.displayName)
                ps.setString(5, account.passwordHash)
                ps.setInt(6, if (account.isActive) 1 else 0)
                ps.setLong(7, account.createdAt)
                ps.setLong(8, account.updatedAt)
                ps.setInt(9, account.version)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun observeSessions(accountId: String): Flow<List<AuthSessionRecord>> = observe { getSessionsOnce(accountId) }

    fun getSessionsOnce(accountId: String): List<AuthSessionRecord> = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM auth_sessions WHERE accountId = ? ORDER BY createdAt DESC").use { ps ->
            ps.setString(1, accountId)
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(readSession(rs)) }
            }
        }
    }

    fun upsertSession(session: AuthSessionRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT INTO auth_sessions (id, accountId, deviceId, deviceName, platform, ipAddress, isCurrent, isRevoked, createdAt, expiresAt)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                   ON CONFLICT(id) DO UPDATE SET
                   deviceName=excluded.deviceName, platform=excluded.platform, ipAddress=excluded.ipAddress,
                   isCurrent=excluded.isCurrent, isRevoked=excluded.isRevoked, expiresAt=excluded.expiresAt"""
            ).use { ps ->
                ps.setString(1, session.id)
                ps.setString(2, session.accountId)
                ps.setString(3, session.deviceId)
                ps.setString(4, session.deviceName)
                ps.setString(5, session.platform)
                ps.setString(6, session.ipAddress)
                ps.setInt(7, if (session.isCurrent) 1 else 0)
                ps.setInt(8, if (session.isRevoked) 1 else 0)
                ps.setLong(9, session.createdAt)
                ps.setLong(10, session.expiresAt)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun revokeSession(sessionId: String) {
        withConnection { conn ->
            conn.prepareStatement("UPDATE auth_sessions SET isRevoked = 1, isCurrent = 0 WHERE id = ?").use { ps ->
                ps.setString(1, sessionId)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun revokeAllSessions(accountId: String) {
        withConnection { conn ->
            conn.prepareStatement("UPDATE auth_sessions SET isRevoked = 1, isCurrent = 0 WHERE accountId = ?").use { ps ->
                ps.setString(1, accountId)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun upsertDevice(device: DeviceRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT INTO devices (id, accountId, deviceName, osType, osVersion, lastActiveAt, isCurrentDevice, isTrusted)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                   ON CONFLICT(id) DO UPDATE SET
                   deviceName=excluded.deviceName, osVersion=excluded.osVersion,
                   lastActiveAt=excluded.lastActiveAt, isCurrentDevice=excluded.isCurrentDevice"""
            ).use { ps ->
                ps.setString(1, device.id)
                ps.setString(2, device.accountId)
                ps.setString(3, device.deviceName)
                ps.setString(4, device.osType)
                ps.setString(5, device.osVersion)
                ps.setLong(6, device.lastActiveAt)
                ps.setInt(7, if (device.isCurrentDevice) 1 else 0)
                ps.setInt(8, if (device.isTrusted) 1 else 0)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    // ==================== DRIVERS & VEHICLES ====================

    fun observeDrivers(accountId: String): Flow<List<DriverRecord>> = observe { getDriversOnce(accountId) }

    fun getDriversOnce(accountId: String): List<DriverRecord> = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM drivers WHERE accountId = ? AND isArchived = 0 ORDER BY name ASC").use { ps ->
            ps.setString(1, accountId)
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(readDriver(rs)) }
            }
        }
    }

    fun getDriverById(id: String): DriverRecord? = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM drivers WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) readDriver(rs) else null }
        }
    }

    fun upsertDriver(d: DriverRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT INTO drivers (id, accountId, name, mobile, whatsappNumber, address, licenceNumber,
                   licenceExpiryDate, availabilityStatus, assignedVehicleId, notes, isArchived,
                   createdAt, updatedAt, version, syncStatus)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                   ON CONFLICT(id) DO UPDATE SET
                   name=excluded.name, mobile=excluded.mobile, whatsappNumber=excluded.whatsappNumber,
                   address=excluded.address, licenceNumber=excluded.licenceNumber,
                   licenceExpiryDate=excluded.licenceExpiryDate, availabilityStatus=excluded.availabilityStatus,
                   assignedVehicleId=excluded.assignedVehicleId, notes=excluded.notes,
                   isArchived=excluded.isArchived, updatedAt=excluded.updatedAt,
                   version=excluded.version, syncStatus=excluded.syncStatus"""
            ).use { ps ->
                ps.setString(1, d.id)
                ps.setString(2, d.accountId)
                ps.setString(3, d.name)
                ps.setString(4, d.mobile)
                ps.setString(5, d.whatsappNumber)
                ps.setString(6, d.address)
                ps.setString(7, d.licenceNumber)
                ps.setString(8, d.licenceExpiryDate)
                ps.setString(9, d.availabilityStatus)
                ps.setString(10, d.assignedVehicleId)
                ps.setString(11, d.notes)
                ps.setInt(12, if (d.isArchived) 1 else 0)
                ps.setLong(13, d.createdAt)
                ps.setLong(14, d.updatedAt)
                ps.setInt(15, d.version)
                ps.setString(16, d.syncStatus)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun observeVehicles(accountId: String): Flow<List<VehicleRecord>> = observe { getVehiclesOnce(accountId) }

    fun getVehiclesOnce(accountId: String): List<VehicleRecord> = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM vehicles WHERE accountId = ? AND isArchived = 0 ORDER BY name ASC").use { ps ->
            ps.setString(1, accountId)
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(readVehicle(rs)) }
            }
        }
    }

    fun getVehicleById(id: String): VehicleRecord? = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM vehicles WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) readVehicle(rs) else null }
        }
    }

    fun upsertVehicle(v: VehicleRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT INTO vehicles (id, accountId, name, registrationNumber, model, vehicleType, seatingCapacity,
                   insuranceExpiryDate, fitnessExpiryDate, permitExpiryDate, availabilityStatus, defaultPerKmRate,
                   isArchived, createdAt, updatedAt, version, syncStatus)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                   ON CONFLICT(id) DO UPDATE SET
                   name=excluded.name, registrationNumber=excluded.registrationNumber, model=excluded.model,
                   vehicleType=excluded.vehicleType, seatingCapacity=excluded.seatingCapacity,
                   insuranceExpiryDate=excluded.insuranceExpiryDate, fitnessExpiryDate=excluded.fitnessExpiryDate,
                   permitExpiryDate=excluded.permitExpiryDate, availabilityStatus=excluded.availabilityStatus,
                   defaultPerKmRate=excluded.defaultPerKmRate, isArchived=excluded.isArchived,
                   updatedAt=excluded.updatedAt, version=excluded.version, syncStatus=excluded.syncStatus"""
            ).use { ps ->
                ps.setString(1, v.id)
                ps.setString(2, v.accountId)
                ps.setString(3, v.name)
                ps.setString(4, v.registrationNumber)
                ps.setString(5, v.model)
                ps.setString(6, v.vehicleType)
                ps.setInt(7, v.seatingCapacity)
                ps.setString(8, v.insuranceExpiryDate)
                ps.setString(9, v.fitnessExpiryDate)
                ps.setString(10, v.permitExpiryDate)
                ps.setString(11, v.availabilityStatus)
                ps.setDouble(12, v.defaultPerKmRate)
                ps.setInt(13, if (v.isArchived) 1 else 0)
                ps.setLong(14, v.createdAt)
                ps.setLong(15, v.updatedAt)
                ps.setInt(16, v.version)
                ps.setString(17, v.syncStatus)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    // ==================== BOOKINGS, PAYMENTS, STATUS HISTORY ====================

    fun observeBookings(accountId: String): Flow<List<BookingRecord>> = observe { getBookingsOnce(accountId) }

    fun getBookingsOnce(accountId: String): List<BookingRecord> = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM bookings WHERE accountId = ? AND isDeleted = 0 ORDER BY updatedAt DESC").use { ps ->
            ps.setString(1, accountId)
            ps.executeQuery().use { rs ->
                buildList { while (rs.next()) add(readBooking(rs)) }
            }
        }
    }

    fun getBookingById(id: String): BookingRecord? = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM bookings WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) readBooking(rs) else null }
        }
    }

    fun getBookingByCode(accountId: String, code: String): BookingRecord? = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM bookings WHERE accountId = ? AND bookingCode = ? LIMIT 1").use { ps ->
            ps.setString(1, accountId)
            ps.setString(2, code)
            ps.executeQuery().use { rs -> if (rs.next()) readBooking(rs) else null }
        }
    }

    fun countAllBookings(accountId: String): Int = withConnection { conn ->
        conn.prepareStatement("SELECT COUNT(*) FROM bookings WHERE accountId = ?").use { ps ->
            ps.setString(1, accountId)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }
    }

    fun upsertBooking(b: BookingRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT INTO bookings (
                   id, accountId, bookingCode, bookingDate, journeyDate, pickupTime,
                   customerName, customerMobile, customerWhatsApp, pickupAddress, destinationAddress,
                   specialInstructions, pickupLat, pickupLng, destinationLat, destinationLng,
                   stopsJson, totalKilometres, tripType, vehicleId, vehicleName, vehicleNumber,
                   driverId, driverName, driverPhone, bookingNotes, perKmRate, baseCharges,
                   tollCharges, driverCharges, nightCharges, parkingCharges, extraCharges, discount,
                   totalAmount, advancePayment, remainingAmount, paymentStatus, bookingStatus,
                   isDeleted, createdAt, updatedAt, version, syncStatus)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                   ON CONFLICT(id) DO UPDATE SET
                   bookingCode=excluded.bookingCode, bookingDate=excluded.bookingDate, journeyDate=excluded.journeyDate,
                   pickupTime=excluded.pickupTime, customerName=excluded.customerName, customerMobile=excluded.customerMobile,
                   customerWhatsApp=excluded.customerWhatsApp, pickupAddress=excluded.pickupAddress,
                   destinationAddress=excluded.destinationAddress, specialInstructions=excluded.specialInstructions,
                   pickupLat=excluded.pickupLat, pickupLng=excluded.pickupLng, destinationLat=excluded.destinationLat,
                   destinationLng=excluded.destinationLng, stopsJson=excluded.stopsJson, totalKilometres=excluded.totalKilometres,
                   tripType=excluded.tripType, vehicleId=excluded.vehicleId, vehicleName=excluded.vehicleName,
                   vehicleNumber=excluded.vehicleNumber, driverId=excluded.driverId, driverName=excluded.driverName,
                   driverPhone=excluded.driverPhone, bookingNotes=excluded.bookingNotes, perKmRate=excluded.perKmRate,
                   baseCharges=excluded.baseCharges, tollCharges=excluded.tollCharges, driverCharges=excluded.driverCharges,
                   nightCharges=excluded.nightCharges, parkingCharges=excluded.parkingCharges, extraCharges=excluded.extraCharges,
                   discount=excluded.discount, totalAmount=excluded.totalAmount, advancePayment=excluded.advancePayment,
                   remainingAmount=excluded.remainingAmount, paymentStatus=excluded.paymentStatus,
                   bookingStatus=excluded.bookingStatus, isDeleted=excluded.isDeleted, updatedAt=excluded.updatedAt,
                   version=excluded.version, syncStatus=excluded.syncStatus"""
            ).use { ps ->
                ps.setString(1, b.id)
                ps.setString(2, b.accountId)
                ps.setString(3, b.bookingCode)
                ps.setString(4, b.bookingDate)
                ps.setString(5, b.journeyDate)
                ps.setString(6, b.pickupTime)
                ps.setString(7, b.customerName)
                ps.setString(8, b.customerMobile)
                ps.setString(9, b.customerWhatsApp)
                ps.setString(10, b.pickupAddress)
                ps.setString(11, b.destinationAddress)
                ps.setString(12, b.specialInstructions)
                ps.setObject(13, b.pickupLat)
                ps.setObject(14, b.pickupLng)
                ps.setObject(15, b.destinationLat)
                ps.setObject(16, b.destinationLng)
                ps.setString(17, b.stopsJson)
                ps.setDouble(18, b.totalKilometres)
                ps.setString(19, b.tripType)
                ps.setString(20, b.vehicleId)
                ps.setString(21, b.vehicleName)
                ps.setString(22, b.vehicleNumber)
                ps.setString(23, b.driverId)
                ps.setString(24, b.driverName)
                ps.setString(25, b.driverPhone)
                ps.setString(26, b.bookingNotes)
                ps.setDouble(27, b.perKmRate)
                ps.setDouble(28, b.baseCharges)
                ps.setDouble(29, b.tollCharges)
                ps.setDouble(30, b.driverCharges)
                ps.setDouble(31, b.nightCharges)
                ps.setDouble(32, b.parkingCharges)
                ps.setDouble(33, b.extraCharges)
                ps.setDouble(34, b.discount)
                ps.setDouble(35, b.totalAmount)
                ps.setDouble(36, b.advancePayment)
                ps.setDouble(37, b.remainingAmount)
                ps.setString(38, b.paymentStatus)
                ps.setString(39, b.bookingStatus)
                ps.setInt(40, if (b.isDeleted) 1 else 0)
                ps.setLong(41, b.createdAt)
                ps.setLong(42, b.updatedAt)
                ps.setInt(43, b.version)
                ps.setString(44, b.syncStatus)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun observePayments(accountId: String): Flow<List<BookingPaymentRecord>> = observe {
        withConnection { conn ->
            conn.prepareStatement("SELECT * FROM booking_payments WHERE accountId = ? ORDER BY createdAt DESC").use { ps ->
                ps.setString(1, accountId)
                ps.executeQuery().use { rs -> buildList { while (rs.next()) add(readPayment(rs)) } }
            }
        }
    }

    fun getPaymentsForBooking(bookingId: String): List<BookingPaymentRecord> = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM booking_payments WHERE bookingId = ? ORDER BY createdAt DESC").use { ps ->
            ps.setString(1, bookingId)
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(readPayment(rs)) } }
        }
    }

    fun upsertPayment(p: BookingPaymentRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT INTO booking_payments (id, accountId, bookingId, bookingCode, amount, paymentType,
                   paymentDate, paymentTime, paymentMethod, notes, createdAt, updatedAt, version, syncStatus)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                   ON CONFLICT(id) DO UPDATE SET
                   amount=excluded.amount, paymentType=excluded.paymentType, paymentDate=excluded.paymentDate,
                   paymentTime=excluded.paymentTime, paymentMethod=excluded.paymentMethod, notes=excluded.notes,
                   updatedAt=excluded.updatedAt, version=excluded.version, syncStatus=excluded.syncStatus"""
            ).use { ps ->
                ps.setString(1, p.id)
                ps.setString(2, p.accountId)
                ps.setString(3, p.bookingId)
                ps.setString(4, p.bookingCode)
                ps.setDouble(5, p.amount)
                ps.setString(6, p.paymentType)
                ps.setString(7, p.paymentDate)
                ps.setString(8, p.paymentTime)
                ps.setString(9, p.paymentMethod)
                ps.setString(10, p.notes)
                ps.setLong(11, p.createdAt)
                ps.setLong(12, p.updatedAt)
                ps.setInt(13, p.version)
                ps.setString(14, p.syncStatus)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun observeStatusHistory(accountId: String): Flow<List<BookingStatusHistoryRecord>> = observe {
        withConnection { conn ->
            conn.prepareStatement("SELECT * FROM booking_status_history WHERE accountId = ? ORDER BY changedAt DESC").use { ps ->
                ps.setString(1, accountId)
                ps.executeQuery().use { rs -> buildList { while (rs.next()) add(readStatusHistory(rs)) } }
            }
        }
    }

    fun insertStatusHistory(h: BookingStatusHistoryRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT OR REPLACE INTO booking_status_history
                   (id, accountId, bookingId, oldStatus, newStatus, note, changedAt, changedByDevice, version, syncStatus)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"""
            ).use { ps ->
                ps.setString(1, h.id)
                ps.setString(2, h.accountId)
                ps.setString(3, h.bookingId)
                ps.setString(4, h.oldStatus)
                ps.setString(5, h.newStatus)
                ps.setString(6, h.note)
                ps.setLong(7, h.changedAt)
                ps.setString(8, h.changedByDevice)
                ps.setInt(9, h.version)
                ps.setString(10, h.syncStatus)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    // ==================== NOTIFICATIONS, BACKUPS, REPORTS, WHATSAPP, SETTINGS, SYNC ====================

    fun observeNotifications(accountId: String): Flow<List<NotificationRecord>> = observe { getNotificationsOnce(accountId) }

    fun getNotificationsOnce(accountId: String): List<NotificationRecord> = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM notifications WHERE accountId = ? ORDER BY createdAt DESC").use { ps ->
            ps.setString(1, accountId)
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(readNotification(rs)) } }
        }
    }

    fun upsertNotification(n: NotificationRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT OR REPLACE INTO notifications
                   (id, accountId, title, message, category, relatedRecordId, isRead, createdAt, updatedAt, version, syncStatus)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"""
            ).use { ps ->
                ps.setString(1, n.id)
                ps.setString(2, n.accountId)
                ps.setString(3, n.title)
                ps.setString(4, n.message)
                ps.setString(5, n.category)
                ps.setString(6, n.relatedRecordId)
                ps.setInt(7, if (n.isRead) 1 else 0)
                ps.setLong(8, n.createdAt)
                ps.setLong(9, n.updatedAt)
                ps.setInt(10, n.version)
                ps.setString(11, n.syncStatus)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun markAllNotificationsRead(accountId: String) {
        withConnection { conn ->
            conn.prepareStatement("UPDATE notifications SET isRead = 1 WHERE accountId = ?").use { ps ->
                ps.setString(1, accountId)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun observeBackups(accountId: String): Flow<List<BackupHistoryRecord>> = observe {
        withConnection { conn ->
            conn.prepareStatement("SELECT * FROM backup_history WHERE accountId = ? ORDER BY createdAt DESC").use { ps ->
                ps.setString(1, accountId)
                ps.executeQuery().use { rs -> buildList { while (rs.next()) add(readBackupHistory(rs)) } }
            }
        }
    }

    fun upsertBackupHistory(b: BackupHistoryRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT OR REPLACE INTO backup_history
                   (id, accountId, fileName, remoteFileId, storageLocation, backupType, sha256Checksum, sizeBytes, recordCount, status, errorMessage, createdAt)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"""
            ).use { ps ->
                ps.setString(1, b.id)
                ps.setString(2, b.accountId)
                ps.setString(3, b.fileName)
                ps.setString(4, b.remoteFileId)
                ps.setString(5, b.storageLocation)
                ps.setString(6, b.backupType)
                ps.setString(7, b.sha256Checksum)
                ps.setLong(8, b.sizeBytes)
                ps.setInt(9, b.recordCount)
                ps.setString(10, b.status)
                ps.setString(11, b.errorMessage)
                ps.setLong(12, b.createdAt)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun observeReports(accountId: String): Flow<List<ReportHistoryRecord>> = observe {
        withConnection { conn ->
            conn.prepareStatement("SELECT * FROM report_history WHERE accountId = ? ORDER BY generatedAt DESC").use { ps ->
                ps.setString(1, accountId)
                ps.executeQuery().use { rs -> buildList { while (rs.next()) add(readReportHistory(rs)) } }
            }
        }
    }

    fun findReport(accountId: String, periodType: String, periodKey: String): ReportHistoryRecord? = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM report_history WHERE accountId = ? AND periodType = ? AND periodKey = ? LIMIT 1").use { ps ->
            ps.setString(1, accountId)
            ps.setString(2, periodType)
            ps.setString(3, periodKey)
            ps.executeQuery().use { rs -> if (rs.next()) readReportHistory(rs) else null }
        }
    }

    fun upsertReportHistory(r: ReportHistoryRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT OR REPLACE INTO report_history
                   (id, accountId, fileName, periodType, periodKey, localFilePath, remoteFileId, storageLocation,
                    bookingCount, totalRevenue, totalReceived, totalPending, uploadStatus, generatedAt, version)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"""
            ).use { ps ->
                ps.setString(1, r.id)
                ps.setString(2, r.accountId)
                ps.setString(3, r.fileName)
                ps.setString(4, r.periodType)
                ps.setString(5, r.periodKey)
                ps.setString(6, r.localFilePath)
                ps.setString(7, r.remoteFileId)
                ps.setString(8, r.storageLocation)
                ps.setInt(9, r.bookingCount)
                ps.setDouble(10, r.totalRevenue)
                ps.setDouble(11, r.totalReceived)
                ps.setDouble(12, r.totalPending)
                ps.setString(13, r.uploadStatus)
                ps.setLong(14, r.generatedAt)
                ps.setInt(15, r.version)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun insertWhatsAppLog(w: WhatsAppMessageRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT OR REPLACE INTO whatsapp_message_history
                   (id, accountId, bookingId, recipientRole, recipientName, recipientPhone, messageType, messagePreview, status, sentAt, version, syncStatus)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"""
            ).use { ps ->
                ps.setString(1, w.id)
                ps.setString(2, w.accountId)
                ps.setString(3, w.bookingId)
                ps.setString(4, w.recipientRole)
                ps.setString(5, w.recipientName)
                ps.setString(6, w.recipientPhone)
                ps.setString(7, w.messageType)
                ps.setString(8, w.messagePreview)
                ps.setString(9, w.status)
                ps.setLong(10, w.sentAt)
                ps.setInt(11, w.version)
                ps.setString(12, w.syncStatus)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun observeSettings(accountId: String): Flow<AppSettingsRecord?> = observe { getSettingsOnce(accountId) }

    fun getSettingsOnce(accountId: String): AppSettingsRecord? = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM app_settings WHERE accountId = ? LIMIT 1").use { ps ->
            ps.setString(1, accountId)
            ps.executeQuery().use { rs -> if (rs.next()) readSettings(rs) else null }
        }
    }

    fun upsertSettings(s: AppSettingsRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT OR REPLACE INTO app_settings
                   (accountId, businessName, defaultPerKmRate, defaultNightCharge, defaultDriverAllowance,
                    autoLocalBackupEnabled, autoCloudBackupEnabled, reminderHoursBefore, expiryReminderDays,
                    languageCode, updatedAt, version, syncStatus)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"""
            ).use { ps ->
                ps.setString(1, s.accountId)
                ps.setString(2, s.businessName)
                ps.setDouble(3, s.defaultPerKmRate)
                ps.setDouble(4, s.defaultNightCharge)
                ps.setDouble(5, s.defaultDriverAllowance)
                ps.setInt(6, if (s.autoLocalBackupEnabled) 1 else 0)
                ps.setInt(7, if (s.autoCloudBackupEnabled) 1 else 0)
                ps.setInt(8, s.reminderHoursBefore)
                ps.setInt(9, s.expiryReminderDays)
                ps.setString(10, s.languageCode)
                ps.setLong(11, s.updatedAt)
                ps.setInt(12, s.version)
                ps.setString(13, s.syncStatus)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun observeSyncHistory(accountId: String): Flow<List<SyncHistoryRecord>> = observe {
        withConnection { conn ->
            conn.prepareStatement("SELECT * FROM sync_history WHERE accountId = ? ORDER BY syncedAt DESC").use { ps ->
                ps.setString(1, accountId)
                ps.executeQuery().use { rs -> buildList { while (rs.next()) add(readSyncHistory(rs)) } }
            }
        }
    }

    fun insertSyncHistory(s: SyncHistoryRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT OR REPLACE INTO sync_history
                   (id, accountId, direction, status, uploadedCount, downloadedCount, conflictCount, message, syncedAt)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)"""
            ).use { ps ->
                ps.setString(1, s.id)
                ps.setString(2, s.accountId)
                ps.setString(3, s.direction)
                ps.setString(4, s.status)
                ps.setInt(5, s.uploadedCount)
                ps.setInt(6, s.downloadedCount)
                ps.setInt(7, s.conflictCount)
                ps.setString(8, s.message)
                ps.setLong(9, s.syncedAt)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun observePendingOps(accountId: String): Flow<List<PendingSyncOpRecord>> = observe { getPendingOpsOnce(accountId) }

    fun getPendingOpsOnce(accountId: String): List<PendingSyncOpRecord> = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM pending_sync_ops WHERE accountId = ? ORDER BY queuedAt ASC").use { ps ->
            ps.setString(1, accountId)
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(readPendingOp(rs)) } }
        }
    }

    fun upsertPendingOp(op: PendingSyncOpRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT OR REPLACE INTO pending_sync_ops
                   (id, accountId, collectionName, recordId, operation, payloadJson, localVersion, queuedAt, retryCount, lastError)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"""
            ).use { ps ->
                ps.setString(1, op.id)
                ps.setString(2, op.accountId)
                ps.setString(3, op.collectionName)
                ps.setString(4, op.recordId)
                ps.setString(5, op.operation)
                ps.setString(6, op.payloadJson)
                ps.setInt(7, op.localVersion)
                ps.setLong(8, op.queuedAt)
                ps.setInt(9, op.retryCount)
                ps.setString(10, op.lastError)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun deletePendingOp(id: String) {
        withConnection { conn ->
            conn.prepareStatement("DELETE FROM pending_sync_ops WHERE id = ?").use { ps ->
                ps.setString(1, id)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    // ==================== CLOUD BACKUP QUEUE ====================

    fun getBackupQueueItem(id: String): BackupQueueRecord? = withConnection { conn ->
        conn.prepareStatement("SELECT * FROM cloud_backup_queue WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> if (rs.next()) readBackupQueue(rs) else null }
        }
    }

    fun getPendingBackupQueueOnce(accountId: String): List<BackupQueueRecord> = withConnection { conn ->
        conn.prepareStatement(
            "SELECT * FROM cloud_backup_queue WHERE accountId = ? AND status IN ('PENDING', 'FAILED_RETRY') ORDER BY updatedAt ASC"
        ).use { ps ->
            ps.setString(1, accountId)
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(readBackupQueue(rs)) } }
        }
    }

    fun upsertBackupQueue(item: BackupQueueRecord) {
        withConnection { conn ->
            conn.prepareStatement(
                """INSERT OR REPLACE INTO cloud_backup_queue
                   (id, accountId, periodKey, remoteFileName, displayFileName, localFilePath, sha256Checksum,
                    bookingCount, status, remoteFileId, retryCount, lastError, updatedAt)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"""
            ).use { ps ->
                ps.setString(1, item.id)
                ps.setString(2, item.accountId)
                ps.setString(3, item.periodKey)
                ps.setString(4, item.remoteFileName)
                ps.setString(5, item.displayFileName)
                ps.setString(6, item.localFilePath)
                ps.setString(7, item.sha256Checksum)
                ps.setInt(8, item.bookingCount)
                ps.setString(9, item.status)
                ps.setString(10, item.remoteFileId)
                ps.setInt(11, item.retryCount)
                ps.setString(12, item.lastError)
                ps.setLong(13, item.updatedAt)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    fun resetRetryableBackupErrors(accountId: String) {
        withConnection { conn ->
            conn.prepareStatement(
                "UPDATE cloud_backup_queue SET status = 'PENDING' WHERE accountId = ? AND status = 'FAILED_RETRY'"
            ).use { ps ->
                ps.setString(1, accountId)
                ps.executeUpdate()
            }
        }
        notifyChanged()
    }

    // ==================== ROW MAPPERS ====================

    private fun readAccount(rs: ResultSet) = AccountRecord(
        id = rs.getString("id"),
        username = rs.getString("username"),
        email = rs.getString("email"),
        displayName = rs.getString("displayName"),
        passwordHash = rs.getString("passwordHash"),
        isActive = rs.getInt("isActive") == 1,
        createdAt = rs.getLong("createdAt"),
        updatedAt = rs.getLong("updatedAt"),
        version = rs.getInt("version")
    )

    private fun readSession(rs: ResultSet) = AuthSessionRecord(
        id = rs.getString("id"),
        accountId = rs.getString("accountId"),
        deviceId = rs.getString("deviceId"),
        deviceName = rs.getString("deviceName"),
        platform = rs.getString("platform"),
        ipAddress = rs.getString("ipAddress"),
        isCurrent = rs.getInt("isCurrent") == 1,
        isRevoked = rs.getInt("isRevoked") == 1,
        createdAt = rs.getLong("createdAt"),
        expiresAt = rs.getLong("expiresAt")
    )

    private fun readDriver(rs: ResultSet) = DriverRecord(
        id = rs.getString("id"),
        accountId = rs.getString("accountId"),
        name = rs.getString("name"),
        mobile = rs.getString("mobile"),
        whatsappNumber = rs.getString("whatsappNumber"),
        address = rs.getString("address"),
        licenceNumber = rs.getString("licenceNumber"),
        licenceExpiryDate = rs.getString("licenceExpiryDate"),
        availabilityStatus = rs.getString("availabilityStatus"),
        assignedVehicleId = rs.getString("assignedVehicleId"),
        notes = rs.getString("notes"),
        isArchived = rs.getInt("isArchived") == 1,
        createdAt = rs.getLong("createdAt"),
        updatedAt = rs.getLong("updatedAt"),
        version = rs.getInt("version"),
        syncStatus = rs.getString("syncStatus")
    )

    private fun readVehicle(rs: ResultSet) = VehicleRecord(
        id = rs.getString("id"),
        accountId = rs.getString("accountId"),
        name = rs.getString("name"),
        registrationNumber = rs.getString("registrationNumber"),
        model = rs.getString("model"),
        vehicleType = rs.getString("vehicleType"),
        seatingCapacity = rs.getInt("seatingCapacity"),
        insuranceExpiryDate = rs.getString("insuranceExpiryDate"),
        fitnessExpiryDate = rs.getString("fitnessExpiryDate"),
        permitExpiryDate = rs.getString("permitExpiryDate"),
        availabilityStatus = rs.getString("availabilityStatus"),
        defaultPerKmRate = rs.getDouble("defaultPerKmRate"),
        isArchived = rs.getInt("isArchived") == 1,
        createdAt = rs.getLong("createdAt"),
        updatedAt = rs.getLong("updatedAt"),
        version = rs.getInt("version"),
        syncStatus = rs.getString("syncStatus")
    )

    private fun readBooking(rs: ResultSet): BookingRecord {
        fun optDouble(col: String): Double? {
            val v = rs.getObject(col) ?: return null
            return (v as? Number)?.toDouble()
        }
        return BookingRecord(
            id = rs.getString("id"),
            accountId = rs.getString("accountId"),
            bookingCode = rs.getString("bookingCode"),
            bookingDate = rs.getString("bookingDate"),
            journeyDate = rs.getString("journeyDate"),
            pickupTime = rs.getString("pickupTime"),
            customerName = rs.getString("customerName"),
            customerMobile = rs.getString("customerMobile"),
            customerWhatsApp = rs.getString("customerWhatsApp"),
            pickupAddress = rs.getString("pickupAddress"),
            destinationAddress = rs.getString("destinationAddress"),
            specialInstructions = rs.getString("specialInstructions"),
            pickupLat = optDouble("pickupLat"),
            pickupLng = optDouble("pickupLng"),
            destinationLat = optDouble("destinationLat"),
            destinationLng = optDouble("destinationLng"),
            stopsJson = rs.getString("stopsJson"),
            totalKilometres = rs.getDouble("totalKilometres"),
            tripType = rs.getString("tripType"),
            vehicleId = rs.getString("vehicleId"),
            vehicleName = rs.getString("vehicleName"),
            vehicleNumber = rs.getString("vehicleNumber"),
            driverId = rs.getString("driverId"),
            driverName = rs.getString("driverName"),
            driverPhone = rs.getString("driverPhone"),
            bookingNotes = rs.getString("bookingNotes"),
            perKmRate = rs.getDouble("perKmRate"),
            baseCharges = rs.getDouble("baseCharges"),
            tollCharges = rs.getDouble("tollCharges"),
            driverCharges = rs.getDouble("driverCharges"),
            nightCharges = rs.getDouble("nightCharges"),
            parkingCharges = rs.getDouble("parkingCharges"),
            extraCharges = rs.getDouble("extraCharges"),
            discount = rs.getDouble("discount"),
            totalAmount = rs.getDouble("totalAmount"),
            advancePayment = rs.getDouble("advancePayment"),
            remainingAmount = rs.getDouble("remainingAmount"),
            paymentStatus = rs.getString("paymentStatus"),
            bookingStatus = rs.getString("bookingStatus"),
            isDeleted = rs.getInt("isDeleted") == 1,
            createdAt = rs.getLong("createdAt"),
            updatedAt = rs.getLong("updatedAt"),
            version = rs.getInt("version"),
            syncStatus = rs.getString("syncStatus")
        )
    }

    private fun readPayment(rs: ResultSet) = BookingPaymentRecord(
        id = rs.getString("id"),
        accountId = rs.getString("accountId"),
        bookingId = rs.getString("bookingId"),
        bookingCode = rs.getString("bookingCode"),
        amount = rs.getDouble("amount"),
        paymentType = rs.getString("paymentType"),
        paymentDate = rs.getString("paymentDate"),
        paymentTime = rs.getString("paymentTime"),
        paymentMethod = rs.getString("paymentMethod"),
        notes = rs.getString("notes"),
        createdAt = rs.getLong("createdAt"),
        updatedAt = rs.getLong("updatedAt"),
        version = rs.getInt("version"),
        syncStatus = rs.getString("syncStatus")
    )

    private fun readStatusHistory(rs: ResultSet) = BookingStatusHistoryRecord(
        id = rs.getString("id"),
        accountId = rs.getString("accountId"),
        bookingId = rs.getString("bookingId"),
        oldStatus = rs.getString("oldStatus"),
        newStatus = rs.getString("newStatus"),
        note = rs.getString("note"),
        changedAt = rs.getLong("changedAt"),
        changedByDevice = rs.getString("changedByDevice"),
        version = rs.getInt("version"),
        syncStatus = rs.getString("syncStatus")
    )

    private fun readNotification(rs: ResultSet) = NotificationRecord(
        id = rs.getString("id"),
        accountId = rs.getString("accountId"),
        title = rs.getString("title"),
        message = rs.getString("message"),
        category = rs.getString("category"),
        relatedRecordId = rs.getString("relatedRecordId"),
        isRead = rs.getInt("isRead") == 1,
        createdAt = rs.getLong("createdAt"),
        updatedAt = rs.getLong("updatedAt"),
        version = rs.getInt("version"),
        syncStatus = rs.getString("syncStatus")
    )

    private fun readBackupHistory(rs: ResultSet) = BackupHistoryRecord(
        id = rs.getString("id"),
        accountId = rs.getString("accountId"),
        fileName = rs.getString("fileName"),
        remoteFileId = rs.getString("remoteFileId"),
        storageLocation = rs.getString("storageLocation"),
        backupType = rs.getString("backupType"),
        sha256Checksum = rs.getString("sha256Checksum"),
        sizeBytes = rs.getLong("sizeBytes"),
        recordCount = rs.getInt("recordCount"),
        status = rs.getString("status"),
        errorMessage = rs.getString("errorMessage"),
        createdAt = rs.getLong("createdAt")
    )

    private fun readReportHistory(rs: ResultSet) = ReportHistoryRecord(
        id = rs.getString("id"),
        accountId = rs.getString("accountId"),
        fileName = rs.getString("fileName"),
        periodType = rs.getString("periodType"),
        periodKey = rs.getString("periodKey"),
        localFilePath = rs.getString("localFilePath"),
        remoteFileId = rs.getString("remoteFileId"),
        storageLocation = rs.getString("storageLocation"),
        bookingCount = rs.getInt("bookingCount"),
        totalRevenue = rs.getDouble("totalRevenue"),
        totalReceived = rs.getDouble("totalReceived"),
        totalPending = rs.getDouble("totalPending"),
        uploadStatus = rs.getString("uploadStatus"),
        generatedAt = rs.getLong("generatedAt"),
        version = rs.getInt("version")
    )

    private fun readSettings(rs: ResultSet) = AppSettingsRecord(
        accountId = rs.getString("accountId"),
        businessName = rs.getString("businessName"),
        defaultPerKmRate = rs.getDouble("defaultPerKmRate"),
        defaultNightCharge = rs.getDouble("defaultNightCharge"),
        defaultDriverAllowance = rs.getDouble("defaultDriverAllowance"),
        autoLocalBackupEnabled = rs.getInt("autoLocalBackupEnabled") == 1,
        autoCloudBackupEnabled = rs.getInt("autoCloudBackupEnabled") == 1,
        reminderHoursBefore = rs.getInt("reminderHoursBefore"),
        expiryReminderDays = rs.getInt("expiryReminderDays"),
        languageCode = rs.getString("languageCode"),
        updatedAt = rs.getLong("updatedAt"),
        version = rs.getInt("version"),
        syncStatus = rs.getString("syncStatus")
    )

    private fun readSyncHistory(rs: ResultSet) = SyncHistoryRecord(
        id = rs.getString("id"),
        accountId = rs.getString("accountId"),
        direction = rs.getString("direction"),
        status = rs.getString("status"),
        uploadedCount = rs.getInt("uploadedCount"),
        downloadedCount = rs.getInt("downloadedCount"),
        conflictCount = rs.getInt("conflictCount"),
        message = rs.getString("message"),
        syncedAt = rs.getLong("syncedAt")
    )

    private fun readPendingOp(rs: ResultSet) = PendingSyncOpRecord(
        id = rs.getString("id"),
        accountId = rs.getString("accountId"),
        collectionName = rs.getString("collectionName"),
        recordId = rs.getString("recordId"),
        operation = rs.getString("operation"),
        payloadJson = rs.getString("payloadJson"),
        localVersion = rs.getInt("localVersion"),
        queuedAt = rs.getLong("queuedAt"),
        retryCount = rs.getInt("retryCount"),
        lastError = rs.getString("lastError")
    )

    private fun readBackupQueue(rs: ResultSet) = BackupQueueRecord(
        id = rs.getString("id"),
        accountId = rs.getString("accountId"),
        periodKey = rs.getString("periodKey"),
        remoteFileName = rs.getString("remoteFileName"),
        displayFileName = rs.getString("displayFileName"),
        localFilePath = rs.getString("localFilePath"),
        sha256Checksum = rs.getString("sha256Checksum"),
        bookingCount = rs.getInt("bookingCount"),
        status = rs.getString("status"),
        remoteFileId = rs.getString("remoteFileId"),
        retryCount = rs.getInt("retryCount"),
        lastError = rs.getString("lastError"),
        updatedAt = rs.getLong("updatedAt")
    )
}

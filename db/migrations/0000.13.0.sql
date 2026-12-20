ALTER TABLE `workout_details`
	ADD COLUMN `heart_rate_secondary` INT DEFAULT NULL
		COMMENT 'Current heart rate of a second device. Contains e.g. the values from the watch when using an external (and more accurate) sensor';

ALTER TABLE `workout`
	ADD COLUMN `device_name` VARCHAR(100) NOT NULL DEFAULT ''
		COMMENT 'Name of the device used for the tracking (e.g. Google Pixel Watch 3)',
	ADD COLUMN `external_device_name` VARCHAR(100) NOT NULL DEFAULT ''
		COMMENT 'Name of a secondary external device used for the tracking (e.g. Polar H10)',
	ADD COLUMN `external_device_source` VARCHAR(100) NOT NULL DEFAULT ''
		COMMENT 'Type of sensor values received from the secondary device (e.g. GPS, HEART_RATE)';

ALTER TABLE `workout`
	ADD COLUMN `state` INT NOT NULL DEFAULT 0
		COMMENT 'State of the workout (0 = finished, 1 = ongoing)';

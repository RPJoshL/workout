package create

import (
	"testing"
	"time"

	"git.rpjosh.de/RPJosh/workout/internal/models"
	"git.rpjosh.de/RPJosh/workout/internal/tests"
	"git.rpjosh.de/RPJosh/workout/pkg/assert"
)

// TestOngoingWorkout tests the whole lifecycle of an ongoing workout:
//  1. CreateOngoingWorkout
//  2. AddPointsToOngoingWorkout twice
//  3. FinishOngoingWorkout with an additional dummy point
//  4. Verification that all points were inserted correctly
func TestOngoingWorkout(t *testing.T) {
	api := &Api{}
	tests.InjectRequestData(api, t)

	startTime := time.Now()

	// 1. Create a new ongoing workout
	file := ongoingWorkout{
		Type:      models.TYPE_CYCLING,
		StartTime: startTime,
	}
	id, err := api.CreateOngoingWorkout(file)
	assert.NoErrorf(t, err, "Failed to create ongoing workout")

	// 2. Add points in two batches with two points each.
	// All points use the default sampling interval of 6 seconds
	firstBatch := []models.GpxPoint{
		{
			Timestamp: startTime,
			Lat:       48.5,
			Lon:       10.5,
			Elevation: 100,
			HeartRate: 120,
		},
		{
			Timestamp: startTime.Add(6 * time.Second),
			Lat:       48.5,
			Lon:       10.51,
			Elevation: 101,
			HeartRate: 121,
		},
	}
	assert.NoErrorf(t, api.AddPointsToOngoingWorkout(id, firstBatch), "Failed to add first batch")

	secondBatch := []models.GpxPoint{
		{
			Timestamp: startTime.Add(12 * time.Second),
			Lat:       48.5,
			Lon:       10.52,
			Elevation: 102,
			HeartRate: 122,
		},
		{
			Timestamp: startTime.Add(18 * time.Second),
			Lat:       48.5,
			Lon:       10.53,
			Elevation: 103,
			HeartRate: 123,
		},
	}
	assert.NoErrorf(t, api.AddPointsToOngoingWorkout(id, secondBatch), "Failed to add second batch")

	// 3. Finish the workout with a final dummy point
	finalFile := models.GpxFile{
		Type: models.TYPE_CYCLING,
		DeviceData: models.DeviceData{
			UseDeviceData: true,
		},
		Points: []models.GpxPoint{
			{
				Timestamp: startTime.Add(24 * time.Second),
				Lat:       48.5,
				Lon:       10.54,
				Elevation: 104,
				HeartRate: 124,
				Distance:  25,
				Steps:     10,
			},
		},
	}

	finished, err := api.FinishOngoingWorkout(id, &finalFile)
	assert.NoErrorf(t, err, "Failed to finish ongoing workout")
	assert.Equal(t, id, finished.Id)
	assert.Equal(t, models.WorkoutStateFinished, finished.State)

	// 4. Verify that all points were inserted correctly by selecting them again
	details := []models.WorkoutDetails{}
	detailSel := api.R().Db.Struct.QuerySlice(&details)
	detailSel.Where().Column(models.WorkoutDetails_WorkoutId, "=", id).Add()
	detailSel.OrderBy("", models.WorkoutDetails_Time, "ASC")
	assert.NoErrorf(t, detailSel.Run(), "Failed to select workout details")
	// The 4 points added before + 1 final point = 5 points
	assert.Equal(t, 5, len(details), "Workout Details count from DB select")

	for i := range details {
		assert.Equal(t, id, details[i].WorkoutId, "Unexpected workout ID of point")

		// Points should have the default sampling interval of 6 seconds
		expectedTime := startTime.Add(time.Duration(i) * 6 * time.Second)
		assert.Equal(t, expectedTime.UTC().Unix(), details[i].Time.UTC().Unix())

		// Check that the values were stored correctly
		assert.Equal(t, float64(48.5), details[i].Latitude, "Unexpected latitude of point")
		assert.Equal(t, 100+i, details[i].Elevation, "Unexpected elevation of point")
		assert.Equal(t, int64(120+i), details[i].HeartRate.Int64, "Unexpected heart rate of point")
	}
}

// TestOngoingWorkoutInvalidPoints tests the validation of points
// that lie outside the allowed time range of an ongoing workout
func TestOngoingWorkoutInvalidPoints(t *testing.T) {
	api := &Api{}
	tests.InjectRequestData(api, t)

	startTime := time.Now()

	file := ongoingWorkout{
		Type:      models.TYPE_CYCLING,
		StartTime: startTime,
	}
	id, err := api.CreateOngoingWorkout(file)
	assert.NoErrorf(t, err, "Failed to create ongoing workout")

	// Point before the start of the workout
	errBefore := api.AddPointsToOngoingWorkout(id, []models.GpxPoint{
		{Timestamp: startTime.Add(-6 * time.Second)},
	})
	if errBefore == nil {
		t.Errorf("Expected error for point before workout start")
	}

	// Point after the max duration (start + 2 * 10h)
	errAfter := api.AddPointsToOngoingWorkout(id, []models.GpxPoint{
		{Timestamp: startTime.Add(21 * time.Hour)},
	})
	if errAfter == nil {
		t.Errorf("Expected error for point after max duration")
	}
}

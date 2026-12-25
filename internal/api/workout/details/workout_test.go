package details

import (
	"testing"
	"time"

	"git.rpjosh.de/RPJosh/workout/internal/models"
	"git.rpjosh.de/RPJosh/workout/internal/tests"
	"git.rpjosh.de/RPJosh/workout/pkg/assert"
)

func mockDate(hour int) time.Time {
	return time.Date(2026, time.April, 6, hour, 0, 0, 0, time.UTC)
}

func TestModifyLocation(t *testing.T) {
	api := &Api{}
	tests.InjectRequestData(api, t)

	// Dummy workout entity
	workout := models.Workout{
		Id:     1001,
		UserId: api.R().User.Id,
		TypeId: models.TYPE_RUNNING,
		Start:  mockDate(10),
		End:    mockDate(11),
	}
	_, err := api.R().Db.Struct.Insert(&workout).Run()
	assert.NoError(t, err)

	// 3 workout details with almost identical location IDs
	details := []models.WorkoutDetails{
		{WorkoutId: workout.Id, Latitude: 48.12345, Longitude: 11.12345, Part: 0},
		{WorkoutId: workout.Id, Latitude: 48.12346, Longitude: 11.12346, Part: 0},
		{WorkoutId: workout.Id, Latitude: 48.12345, Longitude: 11.12347, Part: 0},
	}
	_, err = api.R().Db.Struct.InsertSlice(&details).Run()
	assert.NoError(t, err)

	// Location update should work
	errApi := api.PatchWorkoutLocation(workout.Id, 48.99999, 11.99999)
	assert.NoError(t, errApi)

	// Only the first point of the part should have been updated. All other
	// points are reset to 0/0
	updated := []models.WorkoutDetails{}
	sel := api.R().Db.Struct.QuerySlice(&updated)
	sel.Where().Column(models.WorkoutDetails_WorkoutId, "=", workout.Id).Add()
	sel.OrderBy("", models.WorkoutDetails_Id, "ASC")
	assert.NoError(t, sel.Run())

	assert.Equal(t, 3, len(updated), "Unexpected amount of workout details")
	assert.Equal(t, 48.99999, updated[0].Latitude, "First point should be updated")
	assert.Equal(t, 11.99999, updated[0].Longitude, "First point should be updated")
	assert.Equal(t, float64(0), updated[1].Latitude, "Second point should be reset")
	assert.Equal(t, float64(0), updated[1].Longitude, "Second point should be reset")
	assert.Equal(t, float64(0), updated[2].Latitude, "Third point should be reset")
	assert.Equal(t, float64(0), updated[2].Longitude, "Third point should be reset")

	// 3 other workouts with different lat/lon
	workout2 := models.Workout{
		Id:     1002,
		UserId: api.R().User.Id,
		TypeId: models.TYPE_RUNNING,
		Start:  mockDate(12), End: mockDate(13),
	}
	_, err = api.R().Db.Struct.Insert(&workout2).Run()
	assert.NoError(t, err)
	details2 := []models.WorkoutDetails{
		{WorkoutId: workout2.Id, Latitude: 47.1, Longitude: 10.1, Part: 0},
		{WorkoutId: workout2.Id, Latitude: 48.2, Longitude: 11.2, Part: 0},
		{WorkoutId: workout2.Id, Latitude: 49.3, Longitude: 12.3, Part: 0},
	}
	_, err = api.R().Db.Struct.InsertSlice(&details2).Run()
	assert.NoError(t, err)

	// Location update should fail
	errApi = api.PatchWorkoutLocation(workout2.Id, 48.88888, 11.88888)
	assert.ErrorIs(t, errApi, ErrLocationUpdateNotAllowed)
}

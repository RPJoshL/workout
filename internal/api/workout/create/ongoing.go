package create

import (
	"time"

	"git.rpjosh.de/RPJosh/workout/internal/models"
	"git.rpjosh.de/RPJosh/workout/pkg/database"
	"git.rpjosh.de/RPJosh/workout/pkg/errors"
	"github.com/guregu/null/v5"
)

type ongoingWorkout struct {
	Type      int       `json:"type"`
	StartTime time.Time `json:"startTime"`
}

const (
	// Max duration offset after which an ongoing workout
	// can be created
	ongoingOffsetDuration = 10 * time.Hour
)

func (a *Api) CreateOngoingWorkout(in ongoingWorkout) (int, errors.Error) {
	if in.Type != 0 {
		// Validate type
		if err := a.validateType(in.Type); err != nil {
			return 0, err
		}
	}

	// Use dummy values for the workout header. This will be overwritten
	// when finishing the workout
	workout := models.Workout{
		UserId: a.R().User.Id,
		Start:  in.StartTime,
		End:    in.StartTime,
		TypeId: in.Type,
		Name:   a.getTypeName(in.Type),
		State:  models.WorkoutStateOngoing,
	}
	workout.ToDB()

	id, err := a.R().Db.Struct.Insert(&workout).Run()
	if err != nil {
		return 0, err.GetResponse().Log("Failed to insert ongoing workout", err, a)
	}

	return int(id), nil
}

// getOngoingWorkout returns the workout header of an ongoing workout
// with the provided ID that belongs to the current user
func (a *Api) getOngoingWorkout(id int) (workout models.Workout, err errors.Error) {
	sel := a.R().Db.Struct.Query(&workout)
	sel.Where().Column(models.Workout_Id, "=", id).Add()
	sel.Where().Column(models.Workout_UserId, "=", a.R().User.Id).Add()
	sel.Where().Column(models.Workout_State, "=", models.WorkoutStateOngoing).Add()

	if err := sel.Run(); err != nil {
		if err.Type() == database.NoRows {
			return workout, ErrWorkoutNotFound
		}

		return workout, err.GetResponse().Log("Failed to query ongoing workout", err, a)
	}

	return workout, nil
}

func (a *Api) AddPointsToOngoingWorkout(id int, points []models.GpxPoint) errors.Error {
	if len(points) == 0 {
		return nil
	}

	workout, err := a.getOngoingWorkout(id)
	if err != nil {
		return err
	}

	maxTime := workout.Start.Add(2 * ongoingOffsetDuration)
	details := make([]models.WorkoutDetails, 0, len(points))
	for _, p := range points {
		// Validate timestamp of points
		if p.Timestamp.Before(workout.Start) || p.Timestamp.After(maxTime) {
			return errors.BadRequest("timestamp is too far away from workout start")
		}

		details = append(details, gpxPointToWorkoutDetails(p, id))
	}

	if _, err := a.R().Db.Struct.InsertSlice(&details).Run(); err != nil {
		return err.GetResponse().Log("Failed to insert workout points", err, a)
	}

	return nil
}

func (a *Api) FinishOngoingWorkout(id int, workout *models.GpxFile) (*models.Workout, errors.Error) {
	// Insert remaining points provided by the user. It's easier to handle
	// all points together over DB to avoid logic errors
	if err := a.AddPointsToOngoingWorkout(id, workout.Points); err != nil {
		return nil, err
	}

	if _, err := a.getOngoingWorkout(id); err != nil {
		return nil, err
	}

	// Get all workout points sorted by timestamp
	details := []models.WorkoutDetails{}
	sel := a.R().Db.Struct.QuerySlice(&details)
	sel.Where().Column(models.WorkoutDetails_WorkoutId, "=", id).Add()
	sel.OrderBy("", models.WorkoutDetails_Time, "ASC")
	if err := sel.Run(); err != nil {
		return nil, err.GetResponse().Log("Failed to query workout points of ongoing workout", err, a)
	}

	trans, err := a.R().Db.NewTransaction()
	if err != nil {
		return nil, errors.InternalError().Log("Failed to create DB transaction", err, a)
	}

	// Delete the existing ongoing workout. The final workout will be created with the provided header data
	delStmt := "DELETE FROM workout WHERE id = ?"
	if _, err := trans.Db.Exec(delStmt, id); err != nil {
		trans.RollbackTransactionLog()
		return nil, errors.InternalError().Log("Failed to delete ongoing workout", err, a)
	}

	// Use the same ID as the ongoing workout, so the client doesn't lose track of the workout
	workout.Id = id

	workout.Points = make([]models.GpxPoint, 0, len(details))
	for _, d := range details {
		workout.Points = append(workout.Points, workoutDetailsToGpxPoint(&d))
	}

	// Note: transaction is already committed inside function
	createdWorkout, errC := a.CreateWorkoutByApi(workout, trans)
	if errC != nil {
		trans.RollbackTransactionLog()
		return nil, errC
	}

	return createdWorkout, nil
}

func gpxPointToWorkoutDetails(p models.GpxPoint, id int) models.WorkoutDetails {
	rtc := models.WorkoutDetails{
		WorkoutId:    id,
		Time:         p.Timestamp,
		Latitude:     float64(p.Lat),
		Longitude:    float64(p.Lon),
		Elevation:    p.Elevation,
		Speed:        p.Speed,
		Distance:     p.Distance,
		Acceleration: models.AccelerationToBytes(p.Acceleration),
	}

	if p.HorizontalAccuracy != nil {
		rtc.HorizontalAccuracy = null.FloatFrom(*p.HorizontalAccuracy)
	}

	// We don't check which sensor to use here. So the "secondary" is incorrect
	// until we read the workout again from the DB and process it
	if p.HeartRate != 0 {
		rtc.HeartRate = null.IntFrom(int64(p.HeartRate))
	}
	if p.HeartRateExternal != 0 {
		rtc.HeartRateSecondary = null.IntFrom(int64(p.HeartRateExternal))
	}

	if p.Steps > 0 {
		rtc.StepCount = null.IntFrom(int64(p.Steps))
	}

	return rtc
}

func workoutDetailsToGpxPoint(d *models.WorkoutDetails) models.GpxPoint {
	rtc := models.GpxPoint{
		Timestamp:         d.Time,
		Lat:               float32(d.Latitude),
		Lon:               float32(d.Longitude),
		Elevation:         d.Elevation,
		Speed:             d.Speed,
		Distance:          d.Distance,
		HeartRate:         int(d.HeartRate.Int64),
		HeartRateExternal: int(d.HeartRateSecondary.Int64),
		Steps:             int(d.StepCount.Int64),
		Acceleration:      d.GetAcceleration(),
	}

	if d.HorizontalAccuracy.Valid {
		acc := d.HorizontalAccuracy.Float64
		rtc.HorizontalAccuracy = &acc
	}

	return rtc
}

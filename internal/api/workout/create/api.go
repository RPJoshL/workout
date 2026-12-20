package create

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strconv"
	"strings"

	"git.rpjosh.de/RPJosh/workout/internal/api/externalapi"
	"git.rpjosh.de/RPJosh/workout/internal/api/metric"
	"git.rpjosh.de/RPJosh/workout/internal/api/router"
	"git.rpjosh.de/RPJosh/workout/internal/api/utils"
	"git.rpjosh.de/RPJosh/workout/internal/api/workout/shared"
	"git.rpjosh.de/RPJosh/workout/internal/models"
	"git.rpjosh.de/RPJosh/workout/pkg/errors"
	"git.rpjosh.de/RPJosh/workout/pkg/response"
	"github.com/RPJoshL/go-logger"
	"github.com/a-h/templ"
)

type RootComponents interface {
	Main() (templ.Component, string)
}
type DetailsComponents interface {
	Details(id int) (templ.Component, string)
}

type Api struct {
	router.ApiRequest

	// Helper interface that renders main workout component
	// shared across different pages
	Root    RootComponents
	Details DetailsComponents

	Metric metric.Api

	Shared      shared.Shared
	ExternalAPI *externalapi.Api
}

var (
	ErrFileToLarge = errors.NewError("#workout.fileToLarge", 413)
	ErrFileRead    = errors.BadRequest("#workout.fileError")
)

func (a *Api) GetRouter() *router.Router {
	routes := router.Routes{
		router.NewRoute(
			"CreateWorkoutPage",
			"GET",
			"/new",
			a.CreateWorkoutPage,
			router.Options{},
		),
		router.NewRoute(
			"UpdateWorkoutPage",
			"GET",
			"/{id}/update",
			a.UpdateWorkoutPage,
			router.Options{},
		),
		router.NewRoute(
			"CreateWorkout",
			"POST",
			"/",
			a.CreateNewWorkout,
			router.Options{},
		),
		router.NewRoute(
			"CreateWorkoutApi",
			"POST",
			"/",
			a.CreateNewWorkoutApi,
			router.Options{IsApiEndpoint: true},
		),
		router.NewRoute(
			"MergeWorkout",
			"PUT",
			"/{id1}/merge/{id2}",
			a.MergeWorkoutsEndpoint,
			router.Options{},
		),
		router.NewRoute(
			"MergeWorkout",
			"PUT",
			"/{id1}/merge/{id2}",
			a.MergeWorkoutsEndpoint,
			router.Options{IsApiEndpoint: true},
		),
		router.NewRoute(
			"DownsampleWorkout",
			"POST",
			"/downsample",
			a.DownsampleWorkoutsApi,
			router.Options{},
		),
		router.NewRoute(
			"PostProcessWorkout",
			"POST",
			"/{id}/reprocess",
			a.ReProcessWorkoutApi,
			router.Options{},
		),
		router.NewRoute(
			"CreateOngoingWorkout",
			"POST",
			"/ongoing",
			a.CreateOngoingWorkoutApi,
			router.Options{IsApiEndpoint: true},
		),
		router.NewRoute(
			"AddPointsToOngoingWorkout",
			"PUT",
			"/ongoing/{id}",
			a.AddPointsToOngoingWorkoutApi,
			router.Options{IsApiEndpoint: true},
		),
		router.NewRoute(
			"FinishOngoingWorkout",
			"POST",
			"/ongoing/{id}/finish",
			a.FinishOngoingWorkoutApi,
			router.Options{IsApiEndpoint: true},
		),
	}

	return &router.Router{
		Dependency: a,
		Routes:     routes,
	}
}

type WorkoutCreateUpdate struct {
	Name          string
	Type          int
	File          []byte
	FileName      string
	Tags          []int
	Note          string
	City          string
	PauseDuration int
}

func (a *Api) CreateWorkoutPage(w http.ResponseWriter, r *http.Request) {
	// Get workout data
	data, err := a.GetWorkoutNewEditData(-1)
	if err != nil {
		panic(err)
	}

	// Render page
	main, dep := a.Root.Main()
	a.R().Tmpl.RenderModal(
		a.workoutNewEdit(data), "workout.create",
		main, "/workout/", "generic.appName", "generic.appName", dep,
	)
}

func (a *Api) UpdateWorkoutPage(w http.ResponseWriter, r *http.Request) {
	// Get existing workout to edit
	editWorkout, err := strconv.Atoi(r.PathValue("id"))
	if err != nil {
		panic(errors.BadRequest("Invalid workout id provided"))
	}

	// Get workout data
	data, err := a.GetWorkoutNewEditData(editWorkout)
	if err != nil {
		panic(err)
	}

	// The user can edit the workout directly from details view
	details, dep := a.Details.Details(editWorkout)
	if strings.HasSuffix(r.Header.Get("Hx-Current-Url"), fmt.Sprintf("/workout/%d", editWorkout)) {
		a.R().Tmpl.RenderModal(
			a.workoutNewEdit(data), "workout.details",
			details, fmt.Sprintf("/workout/%d", editWorkout), "generic.appName", "generic.appName", dep,
		)
	} else {
		// Render page
		main, dep := a.Root.Main()
		a.R().Tmpl.RenderModal(
			a.workoutNewEdit(data), "workout.update",
			main, "/workout/", "generic.appName", "generic.appName", dep,
		)
	}
}

func (a *Api) CreateNewWorkout(w http.ResponseWriter, r *http.Request) {
	data := WorkoutCreateUpdate{}
	var err error

	// Parse body and get workout file
	if exit, workoutName, workoutFile := a.fetchWorkoutFile(w, r); exit {
		return
	} else {
		data.File = workoutFile
		data.FileName = workoutName
	}

	// Generic data
	data.Name = r.Form.Get("name")
	data.Note = r.Form.Get("note")
	data.City = r.Form.Get("city")
	activity := r.Form.Get("type")
	if activity != "" {
		if data.Type, err = strconv.Atoi(activity); err != nil {
			errors.BadRequest(a.R().Tr.Getf("generic.numericError", "type", activity)).Write(w, r)
			return
		}
	}

	pauseDuration := r.Form.Get("pauseDuration")
	if pauseDuration != "" {
		if pd, err := strconv.Atoi(pauseDuration); err == nil {
			if pd > 0 {
				data.PauseDuration = pd
			} else if pd == -1 {
				data.PauseDuration = 9999
			}
		} else {
			errors.BadRequest(a.R().Tr.Getf("generic.numericError", "pauseDuration", pauseDuration)).Write(w, r)
			return
		}
	}

	// Tags has to be inspected manually (array)
	for i, t := range r.Form["tags"] {
		tagId, err := strconv.Atoi(t)
		if err != nil {
			errors.BadRequest(a.R().Tr.Getf("generic.numericError", fmt.Sprintf("tags[%d]", i), t)).Write(w, r)
			return
		}

		data.Tags = append(data.Tags, tagId)
	}

	// Get existing workout to update. Updating a workout is not solved in a Rest way!
	id := r.Form.Get("id")
	if id != "" && id != "0" {
		idInt, err := strconv.Atoi(id)
		if err != nil {
			errors.BadRequest(a.R().Tr.Getf("generic.numericError", "id", id)).Write(w, r)
			return
		}

		if err := a.UpdateWorkout(idInt, &data); err != nil {
			err.GetErrorStruct().Log("Failed to update workout %d", err, a, idInt).Write(w, r)
			return
		}

		response.WriteText("Workout updated", 200, w)
		return
	}

	// Create workout
	newWorkout, e := a.CreateWorkout(&data)
	if e != nil {
		e.GetErrorStruct().Log("Failed to create workout", e, a).Write(w, r)
		return
	}

	response.WriteText(strconv.Itoa(newWorkout.Id), 200, w)
}

// parseWorkoutFile parses the "multipart/form-data" body and tries to obtain
// an uploaded file.
// If [exit=true] is returned, you should not write any data to [r] anymore. Errors
// are already handled inside this function.
//
// If no file was found, the returned byte array is empty
func (a *Api) fetchWorkoutFile(w http.ResponseWriter, r *http.Request) (exit bool, filename string, fileContent []byte) {
	exit = true

	// Limit max file size to 5 Mbyte
	if r.ContentLength > utils.MToBytes(10) {
		// We need to parse the multipart data in order to
		logger.Info("Workout file is to big: %d Mbyte", r.ContentLength/1024/1024)
		ErrFileToLarge.Write(w, r)
		return
	}
	// Limit body size if content length is spoofed
	r.Body = http.MaxBytesReader(w, r.Body, utils.MToBytes(10))

	// Parse multipart form value
	if err := r.ParseMultipartForm(utils.MToBytes(2)); err != nil {
		response.WriteText(err.Error(), 400, w)
		return
	}

	// Read the provided file
	file, fileHeader, err := r.FormFile("file")
	if errors.IsGeneric(err, http.ErrMissingFile) {
		return false, "", []byte{}
	} else if err != nil {
		logger.Warning("Failed to read workout file from request: %s", err)
		ErrFileRead.Write(w, r)
		return
	}
	defer file.Close()

	// Read file contents and parse XML
	fileContent, err = io.ReadAll(file)
	if err != nil {
		logger.Warning("Failed to read workout file from request: %s", err)
		ErrFileRead.Write(w, r)
		return
	}

	return false, fileHeader.Filename, fileContent
}

// MergeWorkoutsEndpoint merges two separate workouts into a single one
func (a *Api) MergeWorkoutsEndpoint(w http.ResponseWriter, r *http.Request) {
	// Get workout IDs to merge
	id1, err := strconv.Atoi(r.PathValue("id1"))
	id2, err2 := strconv.Atoi(r.PathValue("id2"))
	if err != nil || err2 != nil {
		response.WriteError(errors.BadRequest("Invalid workout id provided"), w, r)
		return
	}

	if err := a.MergeWorkouts(id1, id2); err != nil {
		err.GetErrorStruct().Write(w, r)
		return
	}

	response.WriteText(a.R().Tr.Get("workout.mergedSuccess"), 200, w)
}

type externalApi struct {
	Key  string `json:"key"`
	Name string `json:"name"`
}

type workoutCreateResponse struct {
	*models.Workout
	ExternalAPIs []externalApi `json:"externalAPIs"`
}

func (a *Api) CreateNewWorkoutApi(w http.ResponseWriter, r *http.Request) {
	gpxFile := models.GpxFile{}
	if err := json.NewDecoder(r.Body).Decode(&gpxFile); err != nil {
		errors.BadRequest("").Log("Failed to decode body: %s", err, a).Write(w, r)
		return
	}

	workout, err := a.CreateWorkoutByApi(&gpxFile, nil)
	if err != nil {
		err.GetErrorStruct().Write(w, r)
		return
	}

	a.writeWorkoutCreateResponse(workout, w, r)
}

// writeWorkoutCreateResponse enriches the created workout for details that are required by the clients
// like the external API configuration
func (a *Api) writeWorkoutCreateResponse(workout *models.Workout, w http.ResponseWriter, r *http.Request) {
	externalAPIs, err := a.ExternalAPI.ResolveExternalAPIsForType(workout.TypeId)
	if err != nil {
		err.GetErrorStruct().Write(w, r)
		return
	}

	externalAPITypes := make([]externalApi, 0, len(externalAPIs))
	for _, api := range externalAPIs {
		conf := api.Config()

		externalAPITypes = append(externalAPITypes, externalApi{
			Key:  string(conf.Type),
			Name: conf.Name,
		})
	}

	response.WriteJson(workoutCreateResponse{
		Workout:      workout,
		ExternalAPIs: externalAPITypes,
	}, 200, w)
}

type downsampleRequest struct {
	Method int   `form:"method"`
	IDs    []int `form:"ids"`
}

func (a *Api) DownsampleWorkoutsApi(w http.ResponseWriter, r *http.Request) {
	req := downsampleRequest{}
	if err := a.R().Parser.Parse(&req, router.RequestParserOptions{Mode: router.ParseModeForm}); err != nil {
		err.GetErrorStruct().Log("Failed to parse request body: %s", err, a).Write(w, r)
		return
	}

	if err := a.DownsampleWorkout(req.IDs, models.SamplingLevel(req.Method)); err != nil {
		err.GetErrorStruct().Write(w, r)
		return
	}

	response.WriteText(a.R().Tr.Get("workout.downsampledSuccess"), 200, w)
}

func (a *Api) ReProcessWorkoutApi(w http.ResponseWriter, r *http.Request) {
	id, err := strconv.Atoi(r.PathValue("id"))
	if err != nil {
		errors.BadRequest("Invalid workout id provided").Write(w, r)
	}

	if err := a.reprocessWorkout(id); err != nil {
		err.GetErrorStruct().Write(w, r)
		return
	}

	response.WriteText(a.R().Tr.Get("workout.postProcessedSuccess"), 200, w)
}

func (a *Api) CreateOngoingWorkoutApi(w http.ResponseWriter, r *http.Request) {
	workout := ongoingWorkout{}
	if err := json.NewDecoder(r.Body).Decode(&workout); err != nil {
		errors.BadRequest("").Log("Failed to decode body: %s", err, a).Write(w, r)
		return
	}

	id, err := a.CreateOngoingWorkout(workout)
	if err != nil {
		err.GetErrorStruct().Log("Failed to create ongoing workout", err, a).Write(w, r)
		return
	}

	response.WriteJson(id, 200, w)
}

func (a *Api) AddPointsToOngoingWorkoutApi(w http.ResponseWriter, r *http.Request) {
	id, err := strconv.Atoi(r.PathValue("id"))
	if err != nil {
		errors.BadRequest("Invalid workout id provided").Write(w, r)
		return
	}

	points := []models.GpxPoint{}
	if err := json.NewDecoder(r.Body).Decode(&points); err != nil {
		errors.BadRequest("").Log("Failed to decode body: %s", err, a).Write(w, r)
		return
	}

	if err := a.AddPointsToOngoingWorkout(id, points); err != nil {
		err.GetErrorStruct().Log("Failed to add %d points to ongoing workout #%d", err, a, len(points), id).Write(w, r)
		return
	}

	response.WriteText("", 200, w)
}

func (a *Api) FinishOngoingWorkoutApi(w http.ResponseWriter, r *http.Request) {
	id, err := strconv.Atoi(r.PathValue("id"))
	if err != nil {
		errors.BadRequest("Invalid workout id provided").Write(w, r)
		return
	}

	workout := models.GpxFile{}
	if err := json.NewDecoder(r.Body).Decode(&workout); err != nil {
		errors.BadRequest("").Log("Failed to decode body: %s", err, a).Write(w, r)
		return
	}

	createdWorkout, e := a.FinishOngoingWorkout(id, &workout)
	if e != nil {
		e.GetErrorStruct().Log("Failed to finish ongoing workout #%d", e, a, id).Write(w, r)
		return
	}

	a.writeWorkoutCreateResponse(createdWorkout, w, r)
}

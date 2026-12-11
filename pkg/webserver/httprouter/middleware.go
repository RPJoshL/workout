package httprouter

import (
	"net/http"
	"slices"
)

// Use appends the provided middlewares to the middleware stack.
// The order is kept present! The middlewares are called in squence
func (r *Mux) Use(handler ...func(next http.Handler) http.Handler) {
	*r.middlewares = append(*r.middlewares, handler...)
}

// wrappWithMiddlewares wrapps the provided handler with the previously
// configured middleware stack
func (r *Mux) wrappWithMiddlewares(handler http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, req *http.Request) {
		//nolint:all Build a chain for all middlewares
		allMiddlewares := append(r.rootMiddlewares, r.middlewares)

		// Call all middlewares in sequence
		var prevHandler http.Handler = handler
		for i := range slices.Backward(allMiddlewares) {
			for a := range slices.Backward(*allMiddlewares[i]) {
				prevHandler = (*allMiddlewares[i])[a](prevHandler)
			}
		}
		prevHandler.ServeHTTP(w, req)
	}
}

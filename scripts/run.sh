# Color definitions
GREEN='\033[0;32m'
NC='\033[0m'

# App settings
export LOGGER_LEVEL="DEBUG"
export SERVER_FQDN="http://192.168.1.15:4020"
export DEV_MODE=true

# Set secret variables
export $(cat ./scripts/secrets | xargs) > /dev/null

if [ "$1" == "ddl" ]; then
	# Use the container db instead of production environment
	export $(cat ./scripts/secrets_test | xargs) > /dev/null

	go run ./cmd/ddl
	exit 0
fi

if [ "$1" == "geonames" ]; then
	go run ./cmd/geonames
	exit 0
fi

if [ "$1" == "modules" ]; then
	export DISABLE_MODULE_MINIFICATION=true
	nodemon --delay 0.2s -e ts --signal SIGTERM --quiet --exec \
	'echo -e "\n'"$GREEN"'[Restarting]'"$NC"'" && make -s modules && sleep 1000000'""
	exit 0
fi

if [ "$1" == "uploader" ]; then
	go run ./cmd/uploader
	exit 0
fi

module="./cmd/workout"

# Run app
nodemon --delay 0.1s -e go,html,yaml,templ,css,scss,reload -i '*_templ.go' -i 'pages.css' -i 'pages.scss' -i 'android/**' --signal SIGTERM --quiet --exec \
'echo -e "\n'"$GREEN"'[Compiling]'"$NC"'" && templ generate > /dev/null && make css > /dev/null 2>&1 || true && go run -ldflags "-X main.Version=0.7.0" '"$module" -- "$@" || exit 1""
#  && make modules > /dev/null 2>&1 || true 

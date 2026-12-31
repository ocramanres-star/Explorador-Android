// Las nubes que no son MEGA ni Google Drive, con rclone (licencia MIT). Kotlin le habla con las mismas órdenes en JSON
// que rclone ofrece a otros programas: https://rclone.org/rc/
//
// Solo se incluyen las nubes que la aplicación ofrece: cada una añade código y dependencias. Antes de añadir otra hay
// que mirar sus licencias, y compilar.sh se niega si alguna es GPL.
package main

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"os"
	"sync"
	"time"

	_ "github.com/rclone/rclone/backend/box"
	_ "github.com/rclone/rclone/backend/dropbox"
	_ "github.com/rclone/rclone/backend/koofr"
	_ "github.com/rclone/rclone/backend/local"
	_ "github.com/rclone/rclone/backend/onedrive"
	_ "github.com/rclone/rclone/backend/pcloud"
	_ "github.com/rclone/rclone/backend/webdav"
	"github.com/rclone/rclone/fs"
	"github.com/rclone/rclone/fs/config"
	"github.com/rclone/rclone/fs/config/configmap"
	_ "github.com/rclone/rclone/fs/operations"
	"github.com/rclone/rclone/fs/rc"
	_ "github.com/rclone/rclone/fs/sync"
	"github.com/rclone/rclone/lib/oauthutil"
	"github.com/rclone/rclone/lib/rest"
	"github.com/rclone/rclone/librclone/librclone"
	"golang.org/x/oauth2"
)

var (
	unaVez      sync.Once
	falloInicio error
)

func init() {
	rc.Add(rc.Call{Path: "motor/iniciar", Fn: iniciar, Title: "Prepara el motor."})
	// Las que se registran sin secreto: así no hay ninguno que guardar en la aplicación.
	for _, nube := range []string{"onedrive", "dropbox"} {
		sinSecreto(nube)
	}
}

// iniciar recibe dónde se guarda la configuración, la clave con la que se cifra y una carpeta para lo provisional.
func iniciar(ctx context.Context, in rc.Params) (rc.Params, error) {
	unaVez.Do(func() {
		var ruta, clave, provisional string
		for nombre, sitio := range map[string]*string{"ruta": &ruta, "clave": &clave, "provisional": &provisional} {
			if *sitio, falloInicio = in.GetString(nombre); falloInicio != nil {
				return
			}
		}
		_ = os.Setenv("TMPDIR", provisional)
		ajustes := fs.GetConfig(ctx)
		ajustes.AskPassword = false
		ajustes.UserAgent = "PiExplorer"
		ajustes.ConnectTimeout = fs.Duration(15 * time.Second)
		ajustes.Timeout = fs.Duration(time.Minute)
		ajustes.LowLevelRetries = 4
		ajustes.LogLevel = fs.LogLevelError
		if falloInicio = config.SetConfigPassword(clave); falloInicio != nil {
			return
		}
		if falloInicio = config.SetConfigPath(ruta); falloInicio != nil {
			return
		}
		librclone.Initialize()
	})
	return nil, falloInicio
}

// sinSecreto cambia cómo se entra en una nube: se comprueba con PKCE que quien pide el permiso es quien lo recibe.
func sinSecreto(nube string) {
	registro, err := fs.Find(nube)
	if err != nil {
		panic(err)
	}
	antes := registro.Config
	registro.Config = func(ctx context.Context, nombre string, m configmap.Mapper, en fs.ConfigIn) (*fs.ConfigOut, error) {
		if id, _ := m.Get(config.ConfigClientID); id == "" {
			return nil, errors.New("falta registrar la aplicación")
		}
		if nube == "onedrive" && en.State == "choose_type" {
			return suUnidad(ctx, nombre, m, antes)
		}
		sale, err := antes(ctx, nombre, m, en)
		if err != nil || sale == nil {
			return sale, err
		}
		if permiso, ok := sale.OAuth.(*oauthutil.Options); ok && permiso.OAuth2Config != nil {
			permiso.OAuth2Config.UsePKCE = true
			if secreto, _ := m.Get(config.ConfigClientSecret); secreto == "" {
				permiso.OAuth2Config.AuthStyle = oauth2.AuthStyleInParams
			}
		}
		return sale, nil
	}
}

// suUnidad elige los archivos de la persona. En la lista de Microsoft pueden salir antes otras unidades internas.
func suUnidad(ctx context.Context, nombre string, m configmap.Mapper, antes func(context.Context, string, configmap.Mapper, fs.ConfigIn) (*fs.ConfigOut, error)) (*fs.ConfigOut, error) {
	sale, err := antes(ctx, nombre, m, fs.ConfigIn{})
	if err != nil {
		return nil, err
	}
	permiso, ok := sale.OAuth.(*oauthutil.Options)
	if !ok {
		return nil, errors.New("rclone ha cambiado la forma de entrar en OneDrive")
	}
	cliente, _, err := oauthutil.NewClient(ctx, nombre, m, permiso.OAuth2Config)
	if err != nil {
		return nil, err
	}
	var unidad struct {
		ID string `json:"id"`
	}
	pedido := rest.Opts{Method: http.MethodGet, RootURL: "https://graph.microsoft.com/v1.0/me/drive"}
	if _, err = rest.NewClient(cliente).CallJSON(ctx, &pedido, nil, &unidad); err != nil {
		return nil, fmt.Errorf("no se ha podido abrir OneDrive: %w", err)
	}
	return fs.ConfigResult("driveid_final", unidad.ID)
}

// pedir ejecuta una orden. La respuesta siempre es JSON; si hay un error, lo lleva en «error».
func pedir(orden, datos string) string {
	respuesta, _ := librclone.RPC(orden, datos)
	return respuesta
}

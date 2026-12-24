package app.explorador

import android.content.Context
import android.view.Menu
import android.view.View
import android.widget.PopupMenu

/** Mientras haya un menú abierto, la barra de la que cuelga no se esconde. */
var hayMenu = false
    private set

fun Context.menu(ancla: View, rellenar: Menu.() -> Unit) = PopupMenu(this, ancla).run {
    menu.setGroupDividerEnabled(true)
    menu.rellenar()
    setOnDismissListener { hayMenu = false }
    show()
    hayMenu = true
}

fun orden(menu: Menu, titulo: String, accion: () -> Unit) {
    menu.add(titulo).setOnMenuItemClickListener {
        accion()
        true
    }
}

fun marca(menu: Menu, titulo: String, puesta: Boolean, accion: (Boolean) -> Unit) {
    menu.add(9, Menu.NONE, Menu.NONE, titulo).setCheckable(true).setChecked(puesta).setOnMenuItemClickListener {
        accion(!puesta)
        true
    }
}

fun <T> opciones(menu: Menu, grupo: Int, valores: List<T>, actual: T, titulo: (T) -> String, accion: (T) -> Unit) {
    valores.forEach { valor ->
        menu.add(grupo, Menu.NONE, Menu.NONE, titulo(valor)).setCheckable(true).setChecked(valor == actual)
            .setOnMenuItemClickListener {
                accion(valor)
                true
            }
    }
    menu.setGroupCheckable(grupo, true, true)
}

//go:build cgo

package main

// #include <stdlib.h>
import "C"

// Los textos van en bytes: el UTF-8 de Java no es el normal y estropea los emojis de los nombres.
//
//export motorPedir
func motorPedir(orden *C.char, datos *C.char) *C.char {
	return C.CString(pedir(C.GoString(orden), C.GoString(datos)))
}

func main() {}

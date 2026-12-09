/// Error de negocio o de almacenamiento con mensaje apto para la interfaz.
class ErrorDatos implements Exception {
  ErrorDatos(this.mensaje, {this.codigo = 'ERROR_DATOS'});

  final String mensaje;
  final String codigo;

  @override
  String toString() => mensaje;
}

/// El stock vigente cambió respecto del esperado que guardó el conteo.
///
/// La base del ajuste se toma al registrar cada cantidad (decisión H-22); si hay
/// ventas o movimientos posteriores, la diferencia puede inflar el stock. La UI
/// solo avisa: no cambia la decisión ni bloquea la confirmación.
bool stockCambioEnConteo(int esperado, int? actual) =>
    actual != null && actual != esperado;

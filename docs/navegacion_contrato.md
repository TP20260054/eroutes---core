# Contrato de navegación (backend eRoutes)

Todos los endpoints exigen `Authorization: Bearer <token>`. Errores en ProblemDetail (`title`, `detail`, `status`); muestra siempre el `detail`. Coordenadas: `{"lat": -12.09, "lng": -77.02}`. Lo marcado (K1) lo agrega el servidor en una actualización: si no aparece en `docs/openapi.json`, trátalo como ausente (null).

## Iniciar: POST /api/v1/navigations
Cuerpo: `{"origen":{lat,lng},"destino":{lat,lng},"preset":"RAPIDA"|"CORTA"|"SEGURA","vehiculoId":5,"configuracion":"REFERENCE"|"RULE"|"AI"}`
- `preset` opcional (por defecto RAPIDA). `vehiculoId` opcional (por defecto el vehículo activo). `configuracion` opcional: NO enviarla salvo que el usuario la elija en modo evaluación; si el servidor no la permite responde 400.
- 201: `{"navegacionId":12,"ruta":RutaDto,"preset":"RAPIDA","pesosUsados":{...},"configuracion":"AI"}`

## RutaDto
`{"criterio":"...","perfil":{"modelo","tipo","velocidadMaximaKmh"},"origen":{"solicitado":{lat,lng},"ajustado":{lat,lng},"distanciaAjusteM":12},"destino":{...},"distanciaM":3150.9,"tiempoEstimadoS":611.8,"metricas":{"exposicionPromedio":0.36,"tramosNoValidadosM":0,"porcentajeNoValidado":100,"crucesRiesgo":4,"costoTotal":123.4},"coordenadas":[{lat,lng}],"tramos":[{"id":1,"nombre":"Avenida X" o null,"tipoVia":"primary","longitudM":112.3,"coordenadas":[{lat,lng}]}],"instrucciones":[...] (K1)}`

## Posición: POST /api/v1/navigations/{id}/position
Cuerpo: `{"lat","lng","velocidadKmh" (obligatoria, 0 a 200, en km/h),"timestamp" (epoch en milisegundos, opcional)}`
200: `{"eventosAledanos":[EventoVialDto],"recalculo":null | {"disparador":"REROUTE"|"BLOCKED"|"POI"|"MANUAL","accion":"MANTENER"|"RECALCULAR_VIGENTE"|"RECALCULAR_SEGURA","usoRespaldo":true,"mensaje":"...","nuevaRuta":RutaDto|null,"exito":true,"tiempoCalculoMs":35},"progreso":{...} (K1)}`
- `nuevaRuta` es null si la acción es MANTENER o no hay alternativa. Si viene, REEMPLAZA la ruta vigente.
- Reglas del servidor (configurables; el cliente no debe asumirlas): desvío (REROUTE) = estar a más de 30 m de la ruta durante 2 muestras seguidas; evento bloqueante a menos de 500 m (BLOCKED); mínimo 15 s entre recálculos.

## Recálculo manual: POST /api/v1/navigations/{id}/recalculations
Cuerpo igual que el de posición. 200: `{"exito":true,"mensaje":"...","nuevaRuta":RutaDto|null}`

## Cierre (K1): POST /api/v1/navigations/{id}/finish → 204 (idempotente).

## Eventos viales
- `POST /api/v1/events` con `{"punto":{lat,lng},"tipo":"BLOQUEO_TOTAL"|"OBRA"|"BACHES_SEVEROS"|"VEHICULO_EN_CICLOVIA","motivo":"texto opcional"}` → 200 `EventoVialDto`.
- `POST /api/v1/events/{id}/resolve` → 200 sin cuerpo (solo su autor; otro usuario recibe error).
- `EventoVialDto`: `{"id","tipo","gravedad" (0 a 1),"tramoId","punto":{lat,lng},"estado":"ACTIVO"|"EXPIRADO"|"RESUELTO","motivo","creadoEn","expiraEn"}`.
- El evento debe caer sobre una vía (hasta ~50 m) dentro de la cobertura; si no, el servidor lo rechaza con error. No hay endpoint de listado: los eventos cercanos llegan en `eventosAledanos` de cada respuesta de posición.

## Instrucciones (K1)
`"instrucciones":[{"indice":0,"tipo":"SALIDA","calle":"Avenida X" o null,"distanciaM":120.5,"tiempoS":20.1,"punto":{lat,lng},"indiceCoordenada":0}]`
- `tipo`: SALIDA, CONTINUAR, GIRO_LIGERO_IZQUIERDA, GIRO_IZQUIERDA, GIRO_LIGERO_DERECHA, GIRO_DERECHA, RETORNO, LLEGADA.
- `calle` es la vía a la que se entra. `distanciaM` es la distancia desde esa maniobra hasta la siguiente. `indiceCoordenada` es el índice en `coordenadas` donde ocurre.

## Progreso (K1)
`"progreso":{"fueraDeRuta":false,"distanciaARutaM":3.2,"distanciaRestanteM":2410.0,"tiempoRestanteS":420.0,"indiceInstruccion":3}`
- `indiceInstruccion` es la próxima maniobra por hacer. `fueraDeRuta` es instantáneo (esta muestra), no la regla de 2 muestras.

## Estados y errores
La sesión de navegación expira tras 120 min sin muestras: la posición responde 404. 401: sesión de usuario vencida. 400: muestra inválida o `configuracion` no habilitada. 503: servicio no disponible.
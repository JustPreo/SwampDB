package com.aaron.swampdb.cuentas

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/*
 * Como se guarda una contrasena: no se guarda. Se guarda un HASH, un calculo que no se puede
 * deshacer. Para comprobar un inicio de sesion se repite el calculo y se comparan resultados.
 *
 *   PBKDF2   repite el calculo miles de veces, para que adivinar por fuerza bruta sea lento
 *   sal      bytes al azar, distintos en cada cuenta: dos contrasenas iguales dan hashes distintos
 *
 * Todo viene incluido en Java; no se usa ninguna libreria extra.
 * El texto guardado es "sal:hash", los dos en Base64.
 */

private const val ITERACIONES = 600_000
private const val BITS = 256

private fun calcular(password: String, sal: ByteArray): ByteArray {
    val datos = PBEKeySpec(password.toCharArray(), sal, ITERACIONES, BITS)
    return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(datos).encoded
}

fun hashear(password: String): String {
    val sal = ByteArray(16)
    SecureRandom().nextBytes(sal)
    val base64 = Base64.getEncoder()
    return base64.encodeToString(sal) + ":" + base64.encodeToString(calcular(password, sal))
}

fun coincide(password: String, guardado: String): Boolean {
    val (sal, hash) = guardado.split(":").map { Base64.getDecoder().decode(it) }
    // isEqual tarda lo mismo acierte o no, asi el tiempo de respuesta no da pistas
    return MessageDigest.isEqual(calcular(password, sal), hash)
}

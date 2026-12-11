/*Lo que tienen en común todos los tableros (damas, ajedrez...) para que Cliente.java
 * pueda usar cualquiera sin saber cuál es:
 *  - se le avisa por el Oyente cuando el jugador local mueve o saca una pieza;
 *  - aplicarMovimiento recibe lo que hizo el rival (celda -1 = la pieza salió del tablero).
 * Los tableros son JPanel, así que se pueden meter directo en una ventana.*/

public interface TableroJuego {

    //Se avisa cuando EL JUGADOR LOCAL mueve o saca una pieza (para mandarlo por UDP al rival)
    interface Oyente {
        void piezaMovida(int pieza, int celda);
    }

    //Movimiento que llegó del otro jugador
    void aplicarMovimiento(int pieza, int celda);
}
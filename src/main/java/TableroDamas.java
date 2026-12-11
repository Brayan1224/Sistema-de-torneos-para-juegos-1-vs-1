/*Tablero de damas (8x8) dibujado en un panel de Swing, sin lógica de juego.
 *  - Cada jugador arrastra SUS fichas a cualquier casilla.
 *  - Para sacar una ficha del tablero se arrastra hacia afuera (a la zona "Fuera del tablero"
 *    o a cualquier lugar fuera del cuadro). Esto sirve con fichas propias y del rival,
 *    porque en damas quien se come una ficha es quien la retira.
 *  - Si una ficha cae encima de otra, esa otra también sale del tablero.
 *  - Las fichas que están "fuera del tablero" se pueden arrastrar de regreso a una casilla vacía
 *    (por si alguien se equivoca al sacarla).
 *
 * Cada ficha y cada casilla tienen un número fijo, así los dos clientes se mandan los
 * movimientos como "ficha X a la casilla Y" (Y = -1 significa "fuera del tablero")
 * y los dos tableros quedan igual.*/

import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;

public class TableroDamas extends JPanel implements TableroJuego {

    public static final int FUERA = -1;
    public static final int LADO = 8;
    public static final int TOTAL_CELDAS = LADO * LADO;
    public static final int PIEZAS_POR_JUGADOR = 12;
    public static final int TOTAL_PIEZAS = 2 * PIEZAS_POR_JUGADOR;

    //false: las fichas se pueden poner en cualquier casilla; true: solo en las oscuras
    private static final boolean SOLO_CASILLAS_OSCURAS = false;
    //true: si una ficha cae encima de otra, la otra sale del tablero
    private static final boolean ELIMINAR_AL_CAER_ENCIMA = true;

    //medidas de dibujo (en pixeles)
    private static final int CASILLA = 60;
    private static final int MARGEN = 16;
    private static final int TAMANIO_TABLERO = LADO * CASILLA;
    private static final int ALTO_BANDEJA = 112;
    private static final int RADIO_PIEZA = 22;
    private static final int RADIO_PIEZA_BANDEJA = 12;

    //colores parecidos a un tablero de madera
    private static final Color CASILLA_CLARA = new Color(0xE9BE6B);
    private static final Color CASILLA_OSCURA = new Color(0x8B4A1E);
    private static final Color MARCO = new Color(0xD9A441);
    private static final Color BORDE_MARCO = new Color(0x9C7424);

    private static final String[] NOMBRE_LADO = {"blancas", "negras"};

    //en qué casilla está cada ficha (FUERA si ya fue eliminada)
    private final int[] posicionPieza = new int[TOTAL_PIEZAS];
    //fichas eliminadas, en el orden en que salieron
    private final List<Integer> eliminadas = new ArrayList<>();

    private final int lado; //0 = blancas (abajo), 1 = negras (ve el tablero girado para tener sus fichas abajo)
    private final Oyente oyente;

    //ficha que se está arrastrando con el mouse
    private int arrastrada = -1;
    private int mouseX;
    private int mouseY;

    public TableroDamas(int lado, Oyente oyente) {
        this.lado = lado;
        this.oyente = oyente;

        //posición inicial: negras (12-23) arriba en las filas 0-2, blancas (0-11) abajo en las filas 5-7
        int negra = PIEZAS_POR_JUGADOR;
        int blanca = 0;
        for (int fila = 0; fila < LADO; fila++) {
            for (int col = 0; col < LADO; col++) {
                if (!esOscura(fila * LADO + col)) {
                    continue;
                }
                if (fila <= 2) {
                    posicionPieza[negra++] = fila * LADO + col;
                } else if (fila >= 5) {
                    posicionPieza[blanca++] = fila * LADO + col;
                }
            }
        }

        int ancho = 2 * MARGEN + TAMANIO_TABLERO;
        int alto = 2 * MARGEN + TAMANIO_TABLERO + ALTO_BANDEJA;
        setPreferredSize(new Dimension(ancho, alto));
        setBackground(Color.WHITE);

        MouseAdapter raton = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                int p = piezaEn(e.getX(), e.getY());
                if (p == -1) {
                    p = piezaEnBandeja(e.getX(), e.getY()); //una pieza que está fuera del tablero
                }
                if (p != -1) {
                    arrastrada = p;
                    mouseX = e.getX();
                    mouseY = e.getY();
                    repaint();
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (arrastrada != -1) {
                    mouseX = e.getX();
                    mouseY = e.getY();
                    repaint();
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (arrastrada == -1) {
                    return;
                }
                int pieza = arrastrada;
                arrastrada = -1;

                int celda = celdaEn(e.getX(), e.getY());
                if (posicionPieza[pieza] == FUERA) {
                    //pieza que estaba fuera del tablero: regresa solo si se suelta en una casilla vacía
                    //(sea propia o del rival, por si alguien se equivocó al sacarla)
                    if (celda != FUERA && casillaPermitida(celda) && !ocupada(celda)) {
                        mover(pieza, celda);
                        avisar(pieza, celda);
                    }
                } else if (celda == FUERA) {
                    //soltada fuera del tablero: la ficha sale (sea propia o del rival)
                    mover(pieza, FUERA);
                    avisar(pieza, FUERA);
                } else if (duenio(pieza) == lado
                        && celda != posicionPieza[pieza]
                        && casillaPermitida(celda)
                        && (ELIMINAR_AL_CAER_ENCIMA || !ocupada(celda))) {
                    //las fichas del rival solo se pueden sacar, no mover
                    mover(pieza, celda);
                    avisar(pieza, celda);
                }
                repaint();
            }
        };
        addMouseListener(raton);
        addMouseMotionListener(raton);
    }

    private void avisar(int pieza, int celda) {
        if (oyente != null) {
            oyente.piezaMovida(pieza, celda);
        }
    }

    //Movimiento que llegó del otro jugador por UDP (se valida por si llega algo raro)
    @Override
    public void aplicarMovimiento(int pieza, int celda) {
        if (pieza < 0 || pieza >= TOTAL_PIEZAS || celda < FUERA || celda >= TOTAL_CELDAS) {
            return;
        }
        if (celda == FUERA && posicionPieza[pieza] == FUERA) {
            return; //ya estaba fuera
        }
        mover(pieza, celda);
    }

    //Pone la ficha en la casilla (o la saca si celda == FUERA); si ahí había otra, esa sale
    private void mover(int pieza, int celda) {
        if (celda == FUERA) {
            posicionPieza[pieza] = FUERA;
            eliminadas.add(pieza);
            repaint();
            return;
        }
        for (int q = 0; q < TOTAL_PIEZAS; q++) {
            if (q != pieza && posicionPieza[q] == celda) {
                posicionPieza[q] = FUERA;
                eliminadas.add(q);
            }
        }
        if (posicionPieza[pieza] == FUERA) {
            eliminadas.remove(Integer.valueOf(pieza)); //regresa de "fuera del tablero"
        }
        posicionPieza[pieza] = celda;
        repaint();
    }

    private boolean ocupada(int celda) {
        for (int q = 0; q < TOTAL_PIEZAS; q++) {
            if (posicionPieza[q] == celda) {
                return true;
            }
        }
        return false;
    }

    private boolean esOscura(int celda) {
        return (celda / LADO + celda % LADO) % 2 == 1;
    }

    private boolean casillaPermitida(int celda) {
        return !SOLO_CASILLAS_OSCURAS || esOscura(celda);
    }

    private int duenio(int pieza) {
        return pieza < PIEZAS_POR_JUGADOR ? 0 : 1;
    }

    //Centro en pantalla de una casilla (el jugador 1 ve el tablero girado 180 grados)
    private int px(int celda) {
        int col = celda % LADO;
        if (lado == 1) {
            col = LADO - 1 - col;
        }
        return MARGEN + col * CASILLA + CASILLA / 2;
    }

    private int py(int celda) {
        int fila = celda / LADO;
        if (lado == 1) {
            fila = LADO - 1 - fila;
        }
        return MARGEN + fila * CASILLA + CASILLA / 2;
    }

    //Ficha que está bajo el mouse, o -1
    private int piezaEn(int x, int y) {
        for (int p = 0; p < TOTAL_PIEZAS; p++) {
            int c = posicionPieza[p];
            if (c == FUERA) {
                continue;
            }
            double dx = x - px(c);
            double dy = y - py(c);
            if (dx * dx + dy * dy <= RADIO_PIEZA * RADIO_PIEZA) {
                return p;
            }
        }
        return -1;
    }

    //Centro en pantalla de una pieza que está en la zona "Fuera del tablero"
    //(en filas por color, en el orden en que salieron)
    private int[] centroBandeja(int pieza) {
        int yBandeja = 2 * MARGEN + TAMANIO_TABLERO;
        int d = duenio(pieza);
        int n = 0; //cuántas del mismo color salieron antes
        for (int p : eliminadas) {
            if (p == pieza) {
                break;
            }
            if (duenio(p) == d) {
                n++;
            }
        }
        int x = MARGEN + RADIO_PIEZA_BANDEJA + n * 28;
        int y = yBandeja + 62 + d * 30;
        return new int[]{x, y};
    }

    //Pieza de la zona "Fuera del tablero" que está bajo el mouse, o -1
    private int piezaEnBandeja(int x, int y) {
        int radio = RADIO_PIEZA_BANDEJA + 3;
        for (int p : eliminadas) {
            int[] c = centroBandeja(p);
            double dx = x - c[0];
            double dy = y - c[1];
            if (dx * dx + dy * dy <= radio * radio) {
                return p;
            }
        }
        return -1;
    }

    //Casilla bajo el mouse, o FUERA (-1) si está fuera del tablero
    private int celdaEn(int x, int y) {
        int col = Math.floorDiv(x - MARGEN, CASILLA);
        int fila = Math.floorDiv(y - MARGEN, CASILLA);
        if (col < 0 || col >= LADO || fila < 0 || fila >= LADO) {
            return FUERA;
        }
        if (lado == 1) {
            col = LADO - 1 - col;
            fila = LADO - 1 - fila;
        }
        return fila * LADO + col;
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        //marco y casillas
        int total = 2 * MARGEN + TAMANIO_TABLERO;
        g2.setColor(MARCO);
        g2.fillRect(0, 0, total, total);
        g2.setColor(BORDE_MARCO);
        g2.setStroke(new BasicStroke(2f));
        g2.drawRect(1, 1, total - 3, total - 3);

        for (int c = 0; c < TOTAL_CELDAS; c++) {
            g2.setColor(esOscura(c) ? CASILLA_OSCURA : CASILLA_CLARA);
            g2.fillRect(px(c) - CASILLA / 2, py(c) - CASILLA / 2, CASILLA, CASILLA);
        }

        //fichas en el tablero (la que se arrastra se dibuja al final para que quede encima)
        for (int p = 0; p < TOTAL_PIEZAS; p++) {
            int c = posicionPieza[p];
            if (c != FUERA && p != arrastrada) {
                dibujarPieza(g2, duenio(p), px(c), py(c), RADIO_PIEZA);
            }
        }

        //zona de fichas eliminadas
        int yBandeja = total;
        g2.setColor(new Color(0xBBBBBB));
        g2.setStroke(new BasicStroke(1f));
        g2.drawLine(MARGEN, yBandeja + 4, total - MARGEN, yBandeja + 4);

        g2.setFont(getFont().deriveFont(Font.BOLD, 13f));
        g2.setColor(lado == 0 ? new Color(0x8A6D1F) : Color.BLACK);
        g2.drawString("Juegas con las " + NOMBRE_LADO[lado], MARGEN, yBandeja + 24);

        g2.setFont(getFont().deriveFont(Font.PLAIN, 12f));
        g2.setColor(Color.DARK_GRAY);
        g2.drawString("Fuera del tablero (arrastra una ficha para sacarla o para regresarla)", MARGEN, yBandeja + 42);

        for (int p : eliminadas) {
            if (p != arrastrada) { //la que se está arrastrando se dibuja con el mouse
                int[] centro = centroBandeja(p);
                dibujarPieza(g2, duenio(p), centro[0], centro[1], RADIO_PIEZA_BANDEJA);
            }
        }

        //ficha que se está arrastrando
        if (arrastrada != -1) {
            dibujarPieza(g2, duenio(arrastrada), mouseX, mouseY, RADIO_PIEZA);
        }

        g2.dispose();
    }

    //Ficha con relieve y anillos concéntricos (blancas color hueso, negras)
    private void dibujarPieza(Graphics2D g2, int duenioPieza, int cx, int cy, int radio) {
        //sombra
        g2.setColor(new Color(0, 0, 0, 70));
        g2.fillOval(cx - radio + 2, cy - radio + 3, 2 * radio, 2 * radio);

        Color claro;
        Color oscuro;
        Color anillo;
        Color borde;
        if (duenioPieza == 1) {
            claro = new Color(0x4F4F4F);
            oscuro = new Color(0x0B0B0B);
            anillo = new Color(255, 255, 255, 45);
            borde = Color.BLACK;
        } else {
            claro = new Color(0xEFE3B5);
            oscuro = new Color(0xBA9C55);
            anillo = new Color(90, 60, 10, 70);
            borde = new Color(0x8A7237);
        }

        g2.setPaint(new RadialGradientPaint(
                new Point2D.Float(cx - radio / 3f, cy - radio / 3f), radio * 1.5f,
                new float[]{0f, 1f}, new Color[]{claro, oscuro}));
        g2.fillOval(cx - radio, cy - radio, 2 * radio, 2 * radio);

        g2.setColor(anillo);
        g2.setStroke(new BasicStroke(1.2f));
        for (int i = 1; i <= 4; i++) {
            int r = radio * i / 5;
            g2.drawOval(cx - r, cy - r, 2 * r, 2 * r);
        }

        g2.setColor(borde);
        g2.setStroke(new BasicStroke(1.5f));
        g2.drawOval(cx - radio, cy - radio, 2 * radio, 2 * radio);
    }
}
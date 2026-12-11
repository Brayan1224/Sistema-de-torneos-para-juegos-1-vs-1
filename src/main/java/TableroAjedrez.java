/*Tablero de ajedrez (8x8) dibujado en un panel de Swing, sin lógica de juego.
 * Igual que TableroDamas, implementa TableroJuego (constructor con lado y Oyente, aplicarMovimiento,
 * FUERA), así que Cliente.java crea uno u otro según el juego que elige el servidor.
 *
 *  - Cada jugador arrastra SUS piezas a cualquier casilla (sin validar movimientos).
 *  - Si cae sobre una pieza del rival, esa pieza sale del tablero (captura).
 *  - No se puede soltar una pieza sobre otra propia (regresa a donde estaba).
 *  - Para sacar una pieza se arrastra hacia afuera del tablero (sirve con las propias y
 *    con las del rival).
 *  - Las piezas que están "fuera del tablero" se pueden arrastrar de regreso a una casilla vacía
 *    (por si alguien se equivoca al sacarla).
 *
 * Cada pieza y cada casilla tienen un número fijo, así los dos clientes se mandan los
 * movimientos como "pieza X a la casilla Y" (Y = -1 significa "fuera del tablero")
 * y los dos tableros quedan igual.
 *
 * Numeración (igual para los dos jugadores):
 *  - Casilla = fila * 8 + columna, con la fila 0 arriba (lado de las negras) y la fila 7 abajo.
 *  - Piezas 0-15 blancas (0-7 peones, 8-15 piezas mayores) y 16-31 negras (16-23 peones, 24-31 mayores).
 *
 * Tiene un main de prueba que abre dos tableros conectados entre sí (sin red).*/

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class TableroAjedrez extends JPanel implements TableroJuego {

    public static final int FUERA = -1;
    public static final int LADO = 8;
    public static final int TOTAL_CELDAS = LADO * LADO;
    public static final int PIEZAS_POR_JUGADOR = 16;
    public static final int TOTAL_PIEZAS = 2 * PIEZAS_POR_JUGADOR;

    //tipos de pieza
    private static final int REY = 0;
    private static final int DAMA = 1;
    private static final int TORRE = 2;
    private static final int ALFIL = 3;
    private static final int CABALLO = 4;
    private static final int PEON = 5;

    //orden de las piezas mayores en la primera fila, de izquierda a derecha
    private static final int[] FILA_MAYOR = {TORRE, CABALLO, ALFIL, DAMA, REY, ALFIL, CABALLO, TORRE};

    //símbolos Unicode: sólidos (se usan para rellenar) y huecos (se usan para el contorno)
    private static final String[] SOLIDOS = {"\u265A", "\u265B", "\u265C", "\u265D", "\u265E", "\u265F"};
    private static final String[] HUECOS = {"\u2654", "\u2655", "\u2656", "\u2657", "\u2658", "\u2659"};

    //medidas de dibujo (en pixeles)
    private static final int CASILLA = 60;
    private static final int MARGEN = 22;
    private static final int TAMANIO_TABLERO = LADO * CASILLA;
    private static final int ALTO_BANDEJA = 112;
    private static final int RADIO_PIEZA = 24;
    private static final int RADIO_PIEZA_BANDEJA = 13;

    private static final Color CASILLA_CLARA = new Color(0xF0D9B5);
    private static final Color CASILLA_OSCURA = new Color(0xB58863);
    private static final Color MARCO = new Color(0x6B4A2B);

    private static final String[] NOMBRE_LADO = {"blancas", "negras"};

    //fuente que sepa dibujar las piezas (depende del sistema operativo)
    private final Font fuentePiezas = elegirFuente();

    //tipo de cada pieza y en qué casilla está (FUERA si ya fue eliminada)
    private final int[] tipoPieza = new int[TOTAL_PIEZAS];
    private final int[] posicionPieza = new int[TOTAL_PIEZAS];
    //piezas eliminadas, en el orden en que salieron
    private final List<Integer> eliminadas = new ArrayList<>();

    private final int lado; //0 = blancas (abajo), 1 = negras (ve el tablero girado para tener sus piezas abajo)
    private final Oyente oyente;

    //pieza que se está arrastrando con el mouse
    private int arrastrada = -1;
    private int mouseX;
    private int mouseY;

    public TableroAjedrez(int lado, Oyente oyente) {
        this.lado = lado;
        this.oyente = oyente;

        //posición inicial
        for (int col = 0; col < LADO; col++) {
            //blancas: peones en la fila 6, piezas mayores en la fila 7
            tipoPieza[col] = PEON;
            posicionPieza[col] = 6 * LADO + col;
            tipoPieza[8 + col] = FILA_MAYOR[col];
            posicionPieza[8 + col] = 7 * LADO + col;

            //negras: peones en la fila 1, piezas mayores en la fila 0
            tipoPieza[16 + col] = PEON;
            posicionPieza[16 + col] = 1 * LADO + col;
            tipoPieza[24 + col] = FILA_MAYOR[col];
            posicionPieza[24 + col] = col;
        }

        int ancho = 2 * MARGEN + TAMANIO_TABLERO;
        int alto = ancho + ALTO_BANDEJA;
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
                    if (celda != FUERA && !ocupada(celda)) {
                        mover(pieza, celda);
                        avisar(pieza, celda);
                    }
                } else if (celda == FUERA) {
                    //soltada fuera del tablero: la pieza sale (sea propia o del rival)
                    mover(pieza, FUERA);
                    avisar(pieza, FUERA);
                } else if (duenio(pieza) == lado
                        && celda != posicionPieza[pieza]
                        && !ocupadaPorPropia(celda)) {
                    //las piezas del rival solo se pueden sacar, no mover
                    mover(pieza, celda); //si había una pieza rival, sale (captura)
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

    //Pone la pieza en la casilla (o la saca si celda == FUERA); si ahí había otra, esa sale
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

    private boolean ocupadaPorPropia(int celda) {
        for (int q = 0; q < TOTAL_PIEZAS; q++) {
            if (duenio(q) == lado && posicionPieza[q] == celda) {
                return true;
            }
        }
        return false;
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

    //Pieza que está bajo el mouse, o -1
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
        int x = MARGEN + 16 + n * 28;
        int y = yBandeja + 66 + d * 28;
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

        //marco y casillas (arriba a la izquierda siempre hay una casilla clara)
        int total = 2 * MARGEN + TAMANIO_TABLERO;
        g2.setColor(MARCO);
        g2.fillRect(0, 0, total, total);

        for (int fila = 0; fila < LADO; fila++) {
            for (int col = 0; col < LADO; col++) {
                g2.setColor((fila + col) % 2 == 0 ? CASILLA_CLARA : CASILLA_OSCURA);
                g2.fillRect(MARGEN + col * CASILLA, MARGEN + fila * CASILLA, CASILLA, CASILLA);
            }
        }

        //coordenadas en el marco: letras abajo y números a la izquierda (giradas para las negras)
        g2.setFont(getFont().deriveFont(Font.BOLD, 11f));
        g2.setColor(new Color(0xF0D9B5));
        FontMetrics fm = g2.getFontMetrics();
        for (int i = 0; i < LADO; i++) {
            String letra = String.valueOf((char) ('a' + (lado == 0 ? i : LADO - 1 - i)));
            String numero = String.valueOf(lado == 0 ? LADO - i : i + 1);
            g2.drawString(letra, MARGEN + i * CASILLA + (CASILLA - fm.stringWidth(letra)) / 2,
                    MARGEN + TAMANIO_TABLERO + 15);
            g2.drawString(numero, (MARGEN - fm.stringWidth(numero)) / 2,
                    MARGEN + i * CASILLA + (CASILLA + fm.getAscent()) / 2 - 2);
        }

        //piezas en el tablero (la que se arrastra se dibuja al final para que quede encima)
        for (int p = 0; p < TOTAL_PIEZAS; p++) {
            int c = posicionPieza[p];
            if (c != FUERA && p != arrastrada) {
                dibujarPieza(g2, duenio(p), tipoPieza[p], px(c), py(c), 2f * RADIO_PIEZA);
            }
        }

        //zona de piezas eliminadas
        int yBandeja = total;
        g2.setColor(new Color(0xBBBBBB));
        g2.setStroke(new BasicStroke(1f));
        g2.drawLine(MARGEN, yBandeja + 4, total - MARGEN, yBandeja + 4);

        g2.setFont(getFont().deriveFont(Font.BOLD, 13f));
        g2.setColor(Color.DARK_GRAY);
        g2.drawString("Juegas con las " + NOMBRE_LADO[lado], MARGEN, yBandeja + 24);

        g2.setFont(getFont().deriveFont(Font.PLAIN, 12f));
        g2.drawString("Fuera del tablero (arrastra una pieza para sacarla o para regresarla)", MARGEN, yBandeja + 42);

        //en la bandeja las piezas van sobre un fondo claro para que se vean las blancas
        g2.setColor(new Color(0xE4DCCB));
        g2.fillRoundRect(MARGEN, yBandeja + 50, total - 2 * MARGEN, 58, 10, 10);

        for (int p : eliminadas) {
            if (p != arrastrada) { //la que se está arrastrando se dibuja con el mouse
                int[] centro = centroBandeja(p);
                dibujarPieza(g2, duenio(p), tipoPieza[p], centro[0], centro[1], 2f * RADIO_PIEZA_BANDEJA);
            }
        }

        //pieza que se está arrastrando
        if (arrastrada != -1) {
            dibujarPieza(g2, duenio(arrastrada), tipoPieza[arrastrada], mouseX, mouseY, 2f * RADIO_PIEZA);
        }

        g2.dispose();
    }

    //Dibuja una pieza centrada en (cx, cy): las blancas con relleno blanco y contorno negro,
    //las negras con relleno oscuro
    private void dibujarPieza(Graphics2D g2, int duenioPieza, int tipo, int cx, int cy, float tamanio) {
        Font f = fuentePiezas.deriveFont(tamanio);
        FontRenderContext frc = g2.getFontRenderContext();

        GlyphVector relleno = f.createGlyphVector(frc, SOLIDOS[tipo]);
        Rectangle2D caja = relleno.getVisualBounds();
        float x = (float) (cx - caja.getCenterX());
        float y = (float) (cy - caja.getCenterY());

        //sombra
        g2.setColor(new Color(0, 0, 0, 55));
        g2.drawGlyphVector(relleno, x + 2, y + 2);

        if (duenioPieza == 0) {
            g2.setColor(Color.WHITE);
            g2.drawGlyphVector(relleno, x, y);
            g2.setColor(Color.BLACK);
            g2.drawGlyphVector(f.createGlyphVector(frc, HUECOS[tipo]), x, y);
        } else {
            g2.setColor(new Color(0x1A1A1A));
            g2.drawGlyphVector(relleno, x, y);
        }
    }

    //Busca una fuente instalada que tenga los símbolos de ajedrez
    private static Font elegirFuente() {
        String todos = "\u2654\u2655\u2656\u2657\u2658\u2659\u265A\u265B\u265C\u265D\u265E\u265F";
        String[] candidatas = {"Segoe UI Symbol", "Apple Symbols", "DejaVu Sans", "Noto Sans Symbols2",
                "FreeSerif", "Arial Unicode MS", "Symbola"};
        Set<String> instaladas = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String nombre : candidatas) {
            if (instaladas.contains(nombre)) {
                Font f = new Font(nombre, Font.PLAIN, 40);
                if (f.canDisplayUpTo(todos) == -1) {
                    return f;
                }
            }
        }
        return new Font(Font.SANS_SERIF, Font.PLAIN, 40); //último recurso
    }

    //Prueba sin red: dos tableros (blancas y negras) conectados entre sí
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            TableroAjedrez[] tableros = new TableroAjedrez[2];
            tableros[0] = new TableroAjedrez(0, (pieza, celda) -> tableros[1].aplicarMovimiento(pieza, celda));
            tableros[1] = new TableroAjedrez(1, (pieza, celda) -> tableros[0].aplicarMovimiento(pieza, celda));

            for (int i = 0; i < 2; i++) {
                JFrame ventana = new JFrame("Ajedrez - " + (i == 0 ? "blancas" : "negras"));
                ventana.setContentPane(tableros[i]);
                ventana.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
                ventana.pack();
                ventana.setResizable(false);
                ventana.setLocation(20 + i * (ventana.getWidth() + 20), 20);
                ventana.setVisible(true);
            }
        });
    }
}
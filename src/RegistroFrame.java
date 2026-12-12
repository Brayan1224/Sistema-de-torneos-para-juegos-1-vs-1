/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */

/**
 *
 * @author jonyx
 */
import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

public class RegistroFrame extends JFrame {

    private JTextField txtUsuario;
    private JPasswordField txtPassword;
    private JPasswordField txtConfirmar;
    private JComboBox<String> cmbRol;
    private JButton btnRegistrar;
    private JButton btnVolver;

    // Interfaz sencilla para delegar el envío por socket a Cliente.java
    public interface OnRegistroListener {
        void onIntentarRegistro(String usuario, String password, String rol);
        void onVolverLogin();
    }

    private final OnRegistroListener listener;

    public RegistroFrame(OnRegistroListener listener) {
        this.listener = listener;
        configurarLookAndFeel();
        inicializarComponentes();
    }

    private void configurarLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }
    }

    private void inicializarComponentes() {
        setTitle("Crear cuenta");
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setResizable(false);

        JPanel panelPrincipal = new JPanel();
        panelPrincipal.setLayout(new BoxLayout(panelPrincipal, BoxLayout.Y_AXIS));
        panelPrincipal.setBorder(new EmptyBorder(28, 32, 28, 32));
        panelPrincipal.setBackground(new Color(243, 243, 243));

        // Título principal (estilo idéntico a "Entrar a la sala")
        JLabel lblTitulo = new JLabel("Crear cuenta");
        lblTitulo.setFont(new Font("SansSerif", Font.BOLD, 24));
        lblTitulo.setForeground(Color.BLACK);
        lblTitulo.setAlignmentX(Component.LEFT_ALIGNMENT);

        // Subtítulo gris
        JLabel lblSubtitulo = new JLabel("Regístrate para participar u organizar torneos");
        lblSubtitulo.setFont(new Font("SansSerif", Font.PLAIN, 12));
        lblSubtitulo.setForeground(new Color(115, 115, 115));
        lblSubtitulo.setAlignmentX(Component.LEFT_ALIGNMENT);

        panelPrincipal.add(lblTitulo);
        panelPrincipal.add(Box.createRigidArea(new Dimension(0, 4)));
        panelPrincipal.add(lblSubtitulo);
        panelPrincipal.add(Box.createRigidArea(new Dimension(0, 22)));

        // Campo: Usuario (VARCHAR 30)
        txtUsuario = new JTextField();
        agregarCampo(panelPrincipal, "Usuario", txtUsuario);

        // Campo: Contraseña
        txtPassword = new JPasswordField();
        agregarCampo(panelPrincipal, "Contraseña", txtPassword);

        // Campo: Confirmar contraseña
        txtConfirmar = new JPasswordField();
        agregarCampo(panelPrincipal, "Confirmar contraseña", txtConfirmar);

        // Campo: Rol (CHECK 'JUGADOR' / 'ADMIN')
        cmbRol = new JComboBox<>(new String[]{"JUGADOR", "ADMIN"});
        cmbRol.setFont(new Font("SansSerif", Font.PLAIN, 13));
        cmbRol.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        cmbRol.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel lblRol = new JLabel("Rol");
        lblRol.setFont(new Font("SansSerif", Font.PLAIN, 13));
        lblRol.setAlignmentX(Component.LEFT_ALIGNMENT);
        panelPrincipal.add(lblRol);
        panelPrincipal.add(Box.createRigidArea(new Dimension(0, 5)));
        panelPrincipal.add(cmbRol);
        panelPrincipal.add(Box.createRigidArea(new Dimension(0, 22)));

        // Botón principal: Registrarse
        btnRegistrar = new JButton("Registrarse");
        btnRegistrar.setFont(new Font("SansSerif", Font.PLAIN, 13));
        btnRegistrar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        btnRegistrar.setAlignmentX(Component.LEFT_ALIGNMENT);
        btnRegistrar.setFocusPainted(false);
        btnRegistrar.addActionListener(e -> validarYEnviar());
        panelPrincipal.add(btnRegistrar);

        panelPrincipal.add(Box.createRigidArea(new Dimension(0, 8)));

        // Botón secundario para regresar al login
        btnVolver = new JButton("Ya tengo cuenta");
        btnVolver.setFont(new Font("SansSerif", Font.PLAIN, 12));
        btnVolver.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        btnVolver.setAlignmentX(Component.LEFT_ALIGNMENT);
        btnVolver.setFocusPainted(false);
        btnVolver.addActionListener(e -> {
            if (listener != null) listener.onVolverLogin();
            dispose();
        });
        panelPrincipal.add(btnVolver);

        getRootPane().setDefaultButton(btnRegistrar);
        add(panelPrincipal);
        pack();
        setSize(340, getHeight());
        setLocationRelativeTo(null);
    }

    private void agregarCampo(JPanel contenedor, String etiqueta, JComponent campo) {
        JLabel lbl = new JLabel(etiqueta);
        lbl.setFont(new Font("SansSerif", Font.PLAIN, 13));
        lbl.setAlignmentX(Component.LEFT_ALIGNMENT);

        campo.setFont(new Font("SansSerif", Font.PLAIN, 13));
        campo.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        campo.setAlignmentX(Component.LEFT_ALIGNMENT);

        contenedor.add(lbl);
        contenedor.add(Box.createRigidArea(new Dimension(0, 5)));
        contenedor.add(campo);
        contenedor.add(Box.createRigidArea(new Dimension(0, 14)));
    }

    private void validarYEnviar() {
        String usuario = txtUsuario.getText().trim();
        String pass = new String(txtPassword.getPassword());
        String confirmar = new String(txtConfirmar.getPassword());
        String rol = (String) cmbRol.getSelectedItem();

        if (usuario.isEmpty() || pass.isEmpty() || confirmar.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Completa todos los campos.", "Campos incompletos", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (usuario.length() > 30) {
            JOptionPane.showMessageDialog(this, "El usuario no puede superar los 30 caracteres.", "Usuario muy largo", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (usuario.contains(" ") || usuario.contains("|") || usuario.contains(":")) {
            JOptionPane.showMessageDialog(this, "El usuario no puede contener espacios ni los símbolos '|' o ':'.", "Formato inválido", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!pass.equals(confirmar)) {
            JOptionPane.showMessageDialog(this, "Las contraseñas no coinciden.", "Error de contraseña", JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (listener != null) {
            btnRegistrar.setEnabled(false);
            listener.onIntentarRegistro(usuario, pass, rol);
        }
    }

    public void reactivarBoton() {
        btnRegistrar.setEnabled(true);
    }
}

package app.cotejo.ui;

import app.cotejo.core.Settings;
import app.cotejo.vfs.Profile;
import app.cotejo.vfs.Secrets;
import app.cotejo.vfs.VFile;
import app.cotejo.vfs.Vfs;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.IOException;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextField;

/** Editor of remote connections. */
final class ProfilesDialog {
    private ProfilesDialog() {}

    static void show(Component c) {
        DefaultListModel<Profile> m = new DefaultListModel<>();
        m.addAll(Vfs.profiles);
        JList<Profile> l = new JList<>(m);
        JScrollPane s = new JScrollPane(l);
        s.setPreferredSize(new Dimension(420, 260));
        JButton add = new JButton("Agregar…"), edit = new JButton("Editar…"), del = new JButton("Quitar"), test = new JButton("Probar conexión");
        Runnable store = () -> { Vfs.profiles.clear(); for (int i = 0; i < m.size(); i++) Vfs.profiles.add(m.get(i)); Settings.save(); };
        add.addActionListener(e -> { Profile p = edit(s, new Profile(), m); if (p != null) { m.addElement(p); store.run(); } });
        edit.addActionListener(e -> { int i = l.getSelectedIndex(); if (i < 0) return; Profile p = edit(s, m.get(i), m); if (p != null) { m.set(i, p); Vfs.closeAll(); store.run(); } });
        del.addActionListener(e -> { int i = l.getSelectedIndex(); if (i >= 0 && Ui.confirm(s, "Se quitará la conexión " + m.get(i) + " y su contraseña guardada.", "Quitar")) { m.remove(i); store.run(); } });
        test.addActionListener(e -> { Profile p = l.getSelectedValue(); if (p == null) return; test.setEnabled(false); Ui.bg(() -> { VFile f = Vfs.resolve("profile://" + p.name + "/"); return f.list().size(); }, n -> { test.setEnabled(true); Ui.info(s, "Conexión correcta: " + n + " elementos en la carpeta inicial."); }, x -> { test.setEnabled(true); Ui.error(s, x); }); });
        JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT));
        for (JButton x : new JButton[] {add, edit, del, test}) b.add(x);
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.add(new JLabel("Use profile://nombre/carpeta en cualquier campo de ruta."), BorderLayout.NORTH);
        p.add(s);
        p.add(b, BorderLayout.SOUTH);
        Ui.dialog(c, "Conexiones remotas", p, "Cerrar");
    }

    private static Profile edit(Component c, Profile o, DefaultListModel<Profile> all) {
        JTextField name = new JTextField(o.name, 28), host = new JTextField(o.host), port = new JTextField(o.port > 0 ? String.valueOf(o.port) : ""), user = new JTextField(o.user), key = new JTextField(o.keyFile), path = new JTextField(o.basePath), bucket = new JTextField(o.bucket), region = new JTextField(o.region);
        JComboBox<String> type = new JComboBox<>(Profile.TYPES);
        type.setSelectedItem(o.type);
        JPasswordField pass = new JPasswordField();
        pass.putClientProperty("JTextField.placeholderText", o.secret.isEmpty() ? "Vacía: se pedirá al conectar" : "Guardada; escriba para cambiarla");
        JCheckBox keep = Ui.check("Guardar la contraseña cifrada con mi cuenta de Windows", !o.secret.isEmpty()), tls = Ui.check("TLS implícito (FTPS, puerto 990)", o.implicitTls), agent = Ui.check("Usar el agente SSH", o.agent);
        keep.setEnabled(Secrets.available());
        JLabel hint = new JLabel(" ");
        Runnable up = () -> {
            String t = (String) type.getSelectedItem();
            boolean cloud = t.equals("dropbox") || t.equals("onedrive");
            host.setEnabled(!cloud); port.setEnabled(!cloud && !t.equals("s3") && !t.equals("svn") && !t.equals("webdav")); user.setEnabled(!cloud); key.setEnabled(t.equals("sftp")); agent.setEnabled(t.equals("sftp")); bucket.setEnabled(t.equals("s3")); region.setEnabled(t.equals("s3")); tls.setEnabled(t.equals("ftps"));
            hint.setText(switch (t) { case "s3" -> "Usuario: clave de acceso. Contraseña: clave secreta. Servidor: solo si no es AWS."; case "dropbox" -> "Contraseña: token de acceso creado en la consola de aplicaciones de Dropbox."; case "onedrive" -> "Contraseña: token de Microsoft Graph con permiso Files.ReadWrite."; case "webdav", "svn" -> "Servidor: dirección completa, por ejemplo https://servidor/ruta"; default -> " "; });
        };
        type.addActionListener(e -> up.run());
        up.run();
        while (Ui.dialog(c, "Conexión remota", Ui.form("Nombre", name, "Tipo", type, "Servidor", host, "Puerto", port, "Usuario", user, "Contraseña o token", pass, null, keep, "Archivo de clave", key, null, agent, "Carpeta inicial", path, "Bucket", bucket, "Región", region, null, tls, null, hint))) {
            Profile p = new Profile();
            p.name = name.getText().trim();
            if (p.name.isEmpty() || p.name.contains("/")) { Ui.error(c, "Escriba un nombre sin barras."); continue; }
            boolean dup = false;
            for (int i = 0; i < all.size(); i++) if (all.get(i) != o && all.get(i).name.equalsIgnoreCase(p.name)) dup = true;
            if (dup) { Ui.error(c, "Ya existe una conexión con ese nombre."); continue; }
            try { p.port = port.getText().isBlank() ? 0 : Integer.parseInt(port.getText().trim()); } catch (NumberFormatException e) { Ui.error(c, "El puerto debe ser un número."); continue; }
            p.type = (String) type.getSelectedItem(); p.host = host.getText().trim(); p.user = user.getText().trim(); p.keyFile = key.getText().trim(); p.basePath = path.getText().isBlank() ? "/" : path.getText().trim(); p.bucket = bucket.getText().trim(); p.region = region.getText().trim(); p.implicitTls = tls.isSelected(); p.agent = agent.isSelected();
            String w = new String(pass.getPassword());
            if (w.isEmpty()) { p.password = o.password; p.secret = keep.isSelected() ? o.secret : ""; if (!keep.isSelected() && !o.secret.isEmpty()) p.password = null; }
            else { p.password = w; if (keep.isSelected()) try { p.secret = Secrets.protect(w); } catch (IOException e) { Ui.error(c, e); continue; } }
            return p;
        }
        return null;
    }
}

package com.parking.ui;

import com.parking.dao.EmployeeDAO;
import com.parking.model.AuditLog;
import com.parking.model.DomainEnums.AccountStatus;
import com.parking.model.DomainEnums.UserRole;
import com.parking.model.Employee;
import com.parking.service.AuthenticationService;
import com.parking.util.PasswordUtil;
import com.parking.util.ValidationUtil;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Administrator-only Employee Management and Audit Log Panel.
 */
public class EmployeePanel extends JPanel implements RefreshablePanel {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm:ss");

    private final EmployeeDAO employeeDAO = new EmployeeDAO();
    private final boolean isAdmin;

    private final DefaultTableModel empModel = new DefaultTableModel(
            new Object[]{"ID", "Full Name", "Username", "Role", "Contact", "Status", "Created"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable empTable = new JTable(empModel);

    private final DefaultTableModel auditModel = new DefaultTableModel(
            new Object[]{"Log ID", "Actor", "Action", "Description", "Timestamp"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable auditTable = new JTable(auditModel);

    public EmployeePanel(boolean isAdmin) {
        this.isAdmin = isAdmin;
        setLayout(new BorderLayout(16, 16));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        buildUi();
    }

    private void buildUi() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UIHelper.createPageTitle("Employee Management & Audit Logs",
                "Manage parking operators, roles, salted credentials, and administrative audit trail"), BorderLayout.WEST);
        add(header, BorderLayout.NORTH);

        if (!isAdmin) {
            JPanel restricted = UIHelper.createCardPanel(30);
            restricted.setLayout(new BorderLayout());
            restricted.add(UIHelper.centeredMutedLabel(
                    "Access Restricted: Only Administrators can manage employees or view audit logs."), BorderLayout.CENTER);
            add(restricted, BorderLayout.CENTER);
            return;
        }

        JTabbedPane tabs = new JTabbedPane();

        // Tab 1: Employees
        JPanel empTab = UIHelper.createCardPanel(14);
        empTab.setLayout(new BorderLayout(10, 10));
        UIHelper.styleTable(empTable);

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        toolbar.setOpaque(false);
        JButton addBtn = UIHelper.createPrimaryButton("+ Add Employee");
        JButton editBtn = UIHelper.createSecondaryButton("Edit Details");
        JButton resetPwdBtn = UIHelper.createSecondaryButton("Reset Password");
        JButton deactivateBtn = UIHelper.createDangerButton("Deactivate");

        addBtn.addActionListener(e -> openEmployeeDialog(null));
        editBtn.addActionListener(e -> editSelectedEmployee());
        resetPwdBtn.addActionListener(e -> resetSelectedPassword());
        deactivateBtn.addActionListener(e -> deactivateSelectedEmployee());

        toolbar.add(addBtn);
        toolbar.add(editBtn);
        toolbar.add(resetPwdBtn);
        toolbar.add(deactivateBtn);

        empTab.add(toolbar, BorderLayout.NORTH);
        empTab.add(new JScrollPane(empTable), BorderLayout.CENTER);

        // Tab 2: Audit Logs
        JPanel auditTab = UIHelper.createCardPanel(14);
        auditTab.setLayout(new BorderLayout(10, 10));
        UIHelper.styleTable(auditTable);
        JButton refreshAudit = UIHelper.createSecondaryButton("Refresh Audit Logs");
        refreshAudit.addActionListener(e -> refreshData());
        JPanel auditTop = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        auditTop.setOpaque(false);
        auditTop.add(refreshAudit);
        auditTab.add(auditTop, BorderLayout.NORTH);
        auditTab.add(new JScrollPane(auditTable), BorderLayout.CENTER);

        tabs.addTab("Parking Staff & Operators", empTab);
        tabs.addTab("Security Audit Logs", auditTab);
        add(tabs, BorderLayout.CENTER);
    }

    private Long selectedEmployeeId() {
        int row = empTable.getSelectedRow();
        if (row < 0) {
            UIHelper.showError(this, "Selection", "Select an employee row first.");
            return null;
        }
        int mRow = empTable.convertRowIndexToModel(row);
        return Long.parseLong(String.valueOf(empModel.getValueAt(mRow, 0)));
    }

    private void editSelectedEmployee() {
        Long id = selectedEmployeeId();
        if (id == null) return;
        UIHelper.runAsync(this, () -> employeeDAO.listAllEmployees().stream()
                        .filter(e -> e.getEmployeeId() == id).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Employee not found")),
                this::openEmployeeDialog, err -> UIHelper.showError(this, err));
    }

    private void openEmployeeDialog(Employee existing) {
        boolean isEdit = existing != null;
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this),
                isEdit ? "Edit Employee" : "Add New Employee", JDialog.ModalityType.APPLICATION_MODAL);
        dialog.setSize(420, isEdit ? 300 : 340);
        dialog.setLocationRelativeTo(this);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(6, 6, 6, 6);
        gc.fill = GridBagConstraints.HORIZONTAL;

        JTextField nameField = new JTextField(isEdit ? existing.getEmployeeName() : "", 18);
        JTextField userField = new JTextField(isEdit ? existing.getUsername() : "", 18);
        userField.setEditable(!isEdit);
        JPasswordField passField = new JPasswordField(18);
        JComboBox<UserRole> roleBox = new JComboBox<>(UserRole.values());
        if (isEdit) roleBox.setSelectedItem(existing.getRole());
        JTextField contactField = new JTextField(isEdit ? existing.getContactNumber() : "", 18);
        JComboBox<AccountStatus> statusBox = new JComboBox<>(AccountStatus.values());
        if (isEdit) statusBox.setSelectedItem(existing.getAccountStatus());

        int r = 0;
        gc.gridx = 0; gc.gridy = r; form.add(new JLabel("Full Name *"), gc);
        gc.gridx = 1; form.add(nameField, gc); r++;
        gc.gridx = 0; gc.gridy = r; form.add(new JLabel("Username *"), gc);
        gc.gridx = 1; form.add(userField, gc); r++;
        if (!isEdit) {
            gc.gridx = 0; gc.gridy = r; form.add(new JLabel("Password *"), gc);
            gc.gridx = 1; form.add(passField, gc); r++;
        }
        gc.gridx = 0; gc.gridy = r; form.add(new JLabel("Role *"), gc);
        gc.gridx = 1; form.add(roleBox, gc); r++;
        gc.gridx = 0; gc.gridy = r; form.add(new JLabel("Contact Number *"), gc);
        gc.gridx = 1; form.add(contactField, gc); r++;
        if (isEdit) {
            gc.gridx = 0; gc.gridy = r; form.add(new JLabel("Account Status"), gc);
            gc.gridx = 1; form.add(statusBox, gc); r++;
        }

        JButton saveBtn = UIHelper.createPrimaryButton(isEdit ? "Update Employee" : "Create Employee");
        gc.gridx = 0; gc.gridy = r; gc.gridwidth = 2;
        form.add(saveBtn, gc);

        saveBtn.addActionListener(e -> {
            String name = nameField.getText().trim();
            String username = userField.getText().trim();
            String contact = ValidationUtil.normalizeContactNumber(contactField.getText());
            UserRole role = (UserRole) roleBox.getSelectedItem();

            if (!ValidationUtil.isValidOwnerName(name)) {
                UIHelper.showError(dialog, "Validation", "Enter a valid full name.");
                return;
            }
            if (!ValidationUtil.isValidUsername(username)) {
                UIHelper.showError(dialog, "Validation", "Username must be 3-40 alphanumeric/._- characters.");
                return;
            }
            if (!ValidationUtil.isValidContactNumber(contact)) {
                UIHelper.showError(dialog, "Validation", "Enter a valid 10-12 digit contact number.");
                return;
            }

            if (!isEdit) {
                String rawPwd = new String(passField.getPassword());
                if (!ValidationUtil.isValidPassword(rawPwd)) {
                    UIHelper.showError(dialog, "Validation", "Password must be at least 6 characters.");
                    return;
                }
                UIHelper.runAsync(dialog.getRootPane(), () -> {
                    AuthenticationService.requireAdmin();
                    Employee emp = new Employee();
                    emp.setEmployeeName(name);
                    emp.setUsername(username);
                    emp.setPasswordHash(PasswordUtil.hashPassword(rawPwd));
                    emp.setRole(role);
                    emp.setContactNumber(contact);
                    emp.setAccountStatus(AccountStatus.ACTIVE);
                    Employee created = employeeDAO.createEmployee(emp);
                    employeeDAO.insertAuditLog(AuthenticationService.currentEmployeeId(),
                            AuthenticationService.currentActorUsername(),
                            "EMP_CREATE", "Created employee " + username + " (" + role + ")");
                    return created;
                }, ok -> {
                    dialog.dispose();
                    refreshData();
                }, err -> UIHelper.showError(dialog, err));
            } else {
                AccountStatus status = (AccountStatus) statusBox.getSelectedItem();
                UIHelper.runAsync(dialog.getRootPane(), () -> {
                    AuthenticationService.requireAdmin();
                    employeeDAO.updateEmployee(existing.getEmployeeId(), name, role, contact, status);
                    employeeDAO.insertAuditLog(AuthenticationService.currentEmployeeId(),
                            AuthenticationService.currentActorUsername(),
                            "EMP_UPDATE", "Updated employee " + username + " (Status: " + status + ")");
                    return null;
                }, ok -> {
                    dialog.dispose();
                    refreshData();
                }, err -> UIHelper.showError(dialog, err));
            }
        });

        dialog.setContentPane(form);
        dialog.setVisible(true);
    }

    private void resetSelectedPassword() {
        Long id = selectedEmployeeId();
        if (id == null) return;
        JPasswordField pf = new JPasswordField();
        int ok = JOptionPane.showConfirmDialog(this, pf, "Enter new password (min 6 chars):",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (ok != JOptionPane.OK_OPTION) return;
        String newPwd = new String(pf.getPassword());
        if (!ValidationUtil.isValidPassword(newPwd)) {
            UIHelper.showError(this, "Validation", "Password must be at least 6 characters.");
            return;
        }
        UIHelper.runAsync(this, () -> {
            AuthenticationService.requireAdmin();
            employeeDAO.updatePassword(id, PasswordUtil.hashPassword(newPwd));
            employeeDAO.insertAuditLog(AuthenticationService.currentEmployeeId(),
                    AuthenticationService.currentActorUsername(),
                    "EMP_PWD_RESET", "Reset password for employee ID " + id);
            return null;
        }, done -> UIHelper.showInfo(this, "Success", "Password reset successfully."),
                err -> UIHelper.showError(this, err));
    }

    private void deactivateSelectedEmployee() {
        Long id = selectedEmployeeId();
        if (id == null) return;
        if (!UIHelper.confirm(this, "Deactivate Employee", "Deactivate selected employee account?")) {
            return;
        }
        UIHelper.runAsync(this, () -> {
            AuthenticationService.requireAdmin();
            employeeDAO.deactivateEmployee(id);
            employeeDAO.insertAuditLog(AuthenticationService.currentEmployeeId(),
                    AuthenticationService.currentActorUsername(),
                    "EMP_DEACTIVATE", "Deactivated employee ID " + id);
            return null;
        }, done -> refreshData(), err -> UIHelper.showError(this, err));
    }

    @Override
    public void refreshData() {
        if (!isAdmin) {
            return;
        }
        UIHelper.runAsync(this, () -> new Object[]{
                        employeeDAO.listAllEmployees(),
                        employeeDAO.listAuditLogs(200)
                },
                res -> {
                    @SuppressWarnings("unchecked")
                    List<Employee> emps = (List<Employee>) res[0];
                    @SuppressWarnings("unchecked")
                    List<AuditLog> logs = (List<AuditLog>) res[1];

                    empModel.setRowCount(0);
                    for (Employee e : emps) {
                        empModel.addRow(new Object[]{
                                e.getEmployeeId(), e.getEmployeeName(), e.getUsername(),
                                e.getRole().name(), e.getContactNumber(), e.getAccountStatus().name(),
                                e.getCreatedAt() != null ? e.getCreatedAt().format(DT_FMT) : "-"
                        });
                    }

                    auditModel.setRowCount(0);
                    for (AuditLog l : logs) {
                        auditModel.addRow(new Object[]{
                                l.getLogId(), l.getActorUsername(), l.getAction(), l.getDescription(),
                                l.getCreatedAt() != null ? l.getCreatedAt().format(DT_FMT) : "-"
                        });
                    }
                }, err -> UIHelper.showError(this, err));
    }
}

package dev.coolbot.bot.api.v1.dataobject;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Role;

import java.util.EnumSet;

public class APIRole extends APIObject {

    EnumSet<Permission> permissions;
    private int colorRaw;
    private int position;
    private boolean hoisted;
    private boolean managed;



    public APIRole(Role role) {
        super(role.getId(), role.getName(), APIObjectType.ROLE);
        this.permissions = role.getPermissions();
        this.colorRaw = role.getColorRaw();
        this.position = role.getPosition();
        this.hoisted = role.isHoisted();
        this.managed = role.isManaged() || role.isPublicRole();
    }
    
    public APIRole(Role role, Boolean permissions) {
        super(role.getId(), role.getName(), APIObjectType.ROLE);
        if(permissions == false){
            this.permissions = role.getPermissions();
        }
        colorRaw = role.getColorRaw();
        position = role.getPosition();
        hoisted = role.isHoisted();
        managed = role.isManaged();
    }
}

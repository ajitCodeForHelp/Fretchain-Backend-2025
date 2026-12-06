package com.bt.fretchain.primary.controller.customer;

import com.bt.fretchain.bean.ResponseData;
import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.ForbiddenException;
import com.bt.fretchain.primary.controller._BaseController;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.UserTypeEnum;
import com.bt.fretchain.primary.repository.SystemUserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** The logged-in customer's own profile: name, mobile (read-only, it is the login) and an optional email. */
@RestController
@RequestMapping("/customer/api/profile")
@RequiredArgsConstructor
public class CustomerProfileController extends _BaseController {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final SystemUserRepository users;

    @Getter
    @Setter
    public static class Update {
        @Size(max = 100)
        private String fullName;
        @Size(max = 150)
        private String email;
    }

    @GetMapping
    public ResponseEntity<ResponseData> get() {
        return ok(view(customer()), "record.fetched");
    }

    @PutMapping
    public ResponseEntity<ResponseData> update(@Valid @RequestBody Update req) {
        SystemUser u = customer();
        String name = req.getFullName() == null ? "" : req.getFullName().trim();
        if (name.length() < 2) throw new BadRequestException("profile.name.required");
        String email = req.getEmail() == null ? "" : req.getEmail().trim().toLowerCase();
        if (!email.isEmpty()) {
            if (!EMAIL.matcher(email).matches()) throw new BadRequestException("profile.email.invalid");
            users.findByEmailAndDeletedFalse(email).ifPresent(o -> {
                if (!o.getRecordId().equals(u.getRecordId())) throw new BadRequestException("profile.email.taken");
            });
        }
        u.setFullName(name);
        if (!email.isEmpty() && !email.equalsIgnoreCase(u.getEmail())) { u.setEmail(email); u.setEmailVerified(false); }
        if (email.isEmpty() && u.getEmail() != null && !u.isEmailVerified()) u.setEmail(null);
        users.save(u);
        return ok(view(u), "record.updated");
    }

    private SystemUser customer() {
        SystemUser u = getLoggedInUser();
        if (u == null || u.getUserType() != UserTypeEnum.CUSTOMER) throw new ForbiddenException("access.denied");
        return u;
    }

    private Map<String, Object> view(SystemUser u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userUuid", u.getUuid());
        m.put("fullName", u.getFullName());
        m.put("mobile", u.getMobile());
        m.put("email", u.getEmail());
        m.put("profileCompleted", u.getFullName() != null && !u.getFullName().isBlank());
        return m;
    }

    private ResponseEntity<ResponseData> ok(Object data, String message) {
        return ResponseEntity.ok(ResponseData.builder().statusCode(200).message(message).data(data).build());
    }
}

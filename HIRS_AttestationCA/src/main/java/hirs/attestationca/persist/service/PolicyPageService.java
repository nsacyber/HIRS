package hirs.attestationca.persist.service;

import hirs.attestationca.persist.entity.manager.PolicyRepository;
import hirs.attestationca.persist.entity.userdefined.PolicySettings;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * A service layer class responsible for encapsulating all business logic related to the ACA Policy Page.
 */
@Log4j2
@Service
public class PolicyPageService {
    private final PolicyRepository policyRepository;

    /**
     * Constructor for the Policy Page Service.
     *
     * @param policyRepository policy repository
     */
    @Autowired
    public PolicyPageService(final PolicyRepository policyRepository) {
        this.policyRepository = policyRepository;

        if (this.policyRepository.findFirstByOrderByCreateTimeDesc().isEmpty()) {
            this.policyRepository.saveAndFlush(new PolicySettings("Default",
                    "Settings are configured for no validation flags set."));
        }
    }

    /**
     * Retrieves a fresh load of the default policy from the DB.
     *
     * @return The default Supply Chain Policy
     */
    public PolicySettings getLatestSettings() {
        return policyRepository.findFirstByOrderByCreateTimeDesc()
                .orElse(new PolicySettings("Default",
                        "Settings are configured for no validation flags set."));
    }
    
    public void saveSettings(PolicySettings policySettings) {
        //validate policySettings first?
        String updateTime = Instant.now().toString();
        PolicySettings newSettings = policySettings;
        newSettings.setName(updateTime);
        newSettings.setDescription("Updated policies");
        policyRepository.saveAndFlush(policySettings);
    }

    /**
     * Takes in policy setting states and determines if policy configuration is
     * valid or not. Platform Certificate Attribute Validation must have PC Validation Enabled PC
     * Validation must have EC Validation enabled
     *
     * @param isEcEnabled    EC Validation Policy State
     * @param isPcEnabled    PC Validation Policy State
     * @param isPcAttEnabled Platform Certificate Attribute Validation Policy State
     * @return True if policy combination is valid
     */
    private boolean isPolicyValid(final boolean isEcEnabled, final boolean isPcEnabled,
                                  final boolean isPcAttEnabled) {
        if (isPcAttEnabled && !isPcEnabled) {
            return false;
        } else {
            return !isPcEnabled || isEcEnabled;
        }
    }
}

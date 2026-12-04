package hirs.attestationca.portal.page.controllers;

import hirs.attestationca.persist.entity.userdefined.PolicySettings;
import hirs.attestationca.persist.service.PolicyPageService;
import hirs.attestationca.portal.page.Page;
import hirs.attestationca.persist.dto.PageMessages;
import hirs.attestationca.portal.page.params.NoPageParams;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.view.RedirectView;

import java.net.URISyntaxException;
import java.util.HashMap;
import java.util.Map;

/**
 * Controller for the Policy page.
 */
@Controller
@RequestMapping("/HIRS_AttestationCAPortal/portal/policy")
@Log4j2
public class PolicyPageController extends PageController<NoPageParams> {

    /**
     * Model attribute name used by initPage for the initial data passed to the
     * page.
     */
    public static final String INITIAL_DATA = "initialData";
    /**
     * Model attribute name to identify the policy settings passed to the page.
     */
    public static final String POLICY_SETTINGS = "policySettings";

    private final PolicyPageService policyPageService;

    /**
     * Constructor for the Policy Page Controller.
     *
     * @param policyPageService policy page service
     */
    @Autowired
    public PolicyPageController(final PolicyPageService policyPageService) {
        super(Page.POLICY);
        this.policyPageService = policyPageService;
    }

    /**
     * Returns the path for the view and the data model for the Policy Settings page.
     *
     * @param params The object to map url parameters into.
     * @param model  The data model for the request. Can contain data from redirect.
     * @return the path for the view and data model for the page.
     */
    @Override
    @RequestMapping
    public ModelAndView initPage(final NoPageParams params, final Model model) {
        ModelAndView mav = getBaseModelAndView();

        PolicySettings policySettings = policyPageService.getLatestSettings();
        log.debug("Policy Page Settings: {}", policySettings);

        mav.addObject(POLICY_SETTINGS, policySettings);
        return mav;
    }

    /**
     * This method sends the policy settings from the frontend to the service class for persisting
     * to the backend.
     *
     * @param policySettings to save
     * @param redirectAttributes redirect attributes
     * @return the current page with a success or failure message depending on the save result
     * @throws URISyntaxException if the redirect fails
     */
    @PostMapping("save")
    public RedirectView saveSettings(@ModelAttribute(POLICY_SETTINGS) final PolicySettings policySettings,
                                     final RedirectAttributes redirectAttributes)
            throws URISyntaxException {
        Map<String, Object> model = new HashMap<>();
        PageMessages messages = new PageMessages();
        String message;

        try {
            policyPageService.saveSettings(policySettings);
        } catch (RuntimeException e) {
            message = "Exception thrown while saving policy settings: " + e.getMessage();
            log.warn(message);
            messages.addErrorMessage(message);
            model.put(MESSAGES_ATTRIBUTE, messages);
            return redirectToSelf(new NoPageParams(), model, redirectAttributes);
        }

        message = "Policy settings saved: " + policySettings.getName();
        log.info(message);
        messages.addSuccessMessage(message);
        return redirectToSelf(new NoPageParams(), model, redirectAttributes);
    }
}

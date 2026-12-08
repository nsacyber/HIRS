function toggleGroup(parentInput) {
    const childInput = parentInput.getAttribute("data-child-class");
    const children = document.querySelectorAll('.' + childInput);

    if (parentInput.checked) { //handle switch enabled
        children.forEach(child => {
            child.disabled = false;
        });
    } else { //handle switch disabled
        children.forEach(child => {
            child.checked = false;
            child.disabled = true;
            toggleGroup(child);
        });
    }
}

function toggleHide(parentInput) {
    const childInput = parentInput.getAttribute("data-child-class");
    const children = document.querySelectorAll('.' + childInput);

    children.forEach(child => {
        child.disabled = !parentInput.checked;
        child.hidden = !parentInput.checked;
    });
}
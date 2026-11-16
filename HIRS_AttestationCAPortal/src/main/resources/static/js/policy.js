function toggleGroup(parentInput) {
    const childInput = parentInput.getAttribute("data-child-class");
    const children = document.querySelectorAll('.' + childInput);

    children.forEach(child => {
        if (!parentInput.checked) {
            child.checked = false;
            child.disabled = true;
            if (child.children.length > 0) {
                toggleGroup(child);
            }
        } else {
            child.disabled = false;
        }
    });
}
